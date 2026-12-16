//! The Luau VM host: installs the `task` and `ginger` APIs, owns the module
//! registry and the governor, and ticks cooperative tasks under a per-frame
//! CPU budget.
//!
//! Threading contract: one `Vm` per process, owned by the tick thread. The
//! `Queue` is the only cross-thread surface.

use std::cell::RefCell;
use std::collections::{HashMap, VecDeque};
use std::rc::Rc;
use std::time::Instant;

use mlua::{Function, Lua, RegistryKey, Table, Value};

use crate::config::Settings;
use crate::host::HostOps;
use crate::ipc::{Command, Queue};
use crate::log::{Level, LogRing};
use crate::module::{ModuleManifest, Registry};
use crate::perf::{Governor, GovernorConfig, GovernorOutput};
use crate::scheduler::Scheduler;

struct TickCb {
    id: u64,
    key: RegistryKey,
    tag: Option<String>,
}

struct Shared {
    sched: Scheduler,
    gov: Governor,
    knobs: HashMap<String, f64>,
    log: LogRing,
    tick_cbs: Vec<TickCb>,
    next_cb: u64,
    current_tag: Option<String>,
    pending_quality: Vec<(String, f64)>,
    modules_enabled: u32,
    errors: u64,
    host: HostOps,
}

pub struct StatsData {
    pub tasks: u32,
    pub ticks: u64,
    pub frames: u64,
    pub frame_ms: f64,
    pub p95_ms: f64,
    pub fps: f64,
    pub resolution_scale: f32,
    pub fps_cap: u32,
    pub quality_tier: u32,
    pub thermal: i32,
    pub modules_enabled: u32,
    pub errors: u64,
    pub budget_ms: f64,
}

pub struct Vm {
    lua: Lua,
    shared: Rc<RefCell<Shared>>,
    reg: Registry,
    queue: Queue,
    settings: Settings,
    ticks: u64,
    frames: u64,
    frame_hist: VecDeque<f32>,
    started: Instant,
}

const PRELUDE: &str = r#"
local spawn = __ginger_spawn
task = {}
function task.spawn(f, ...)
    local packed = table.pack(...)
    return spawn(function() return f(table.unpack(packed, 1, packed.n)) end, 0)
end
function task.defer(f, ...)
    local packed = table.pack(...)
    return spawn(function() return f(table.unpack(packed, 1, packed.n)) end, 0)
end
function task.delay(n, f, ...)
    local packed = table.pack(...)
    return spawn(function() return f(table.unpack(packed, 1, packed.n)) end, tonumber(n) or 0)
end
function task.wait(n)
    return coroutine.yield(tonumber(n) or 0)
end
function task.cancel() end
"#;

impl Vm {
    pub fn new(queue: Queue, host: HostOps) -> mlua::Result<Self> {
        let lua = Lua::new();
        let settings = Settings::default();
        let mut cfg = GovernorConfig::default();
        cfg.target_fps = settings.target_fps;
        cfg.min_scale = settings.min_scale;
        cfg.max_scale = settings.max_scale;

        let shared = Rc::new(RefCell::new(Shared {
            sched: Scheduler::new(),
            gov: Governor::new(cfg),
            knobs: HashMap::new(),
            log: LogRing::new(2048),
            tick_cbs: Vec::new(),
            next_cb: 1,
            current_tag: None,
            pending_quality: Vec::new(),
            modules_enabled: 0,
            errors: 0,
            host,
        }));

        let mut vm = Self {
            lua,
            shared,
            reg: Registry::new(),
            queue,
            settings,
            ticks: 0,
            frames: 0,
            frame_hist: VecDeque::with_capacity(180),
            started: Instant::now(),
        };
        vm.install()?;
        Ok(vm)
    }

    fn install(&mut self) -> mlua::Result<()> {
        let globals = self.lua.globals();

        // __ginger_spawn(f, delay) -> id
        {
            let shared = self.shared.clone();
            let f = self.lua.create_function(move |lua, (func, delay): (Function, Option<f64>)| {
                let mut sh = shared.borrow_mut();
                let tag = sh.current_tag.clone();
                let id = sh.sched.spawn(lua, func, delay.unwrap_or(0.0), tag, "task".into())?;
                Ok(id)
            })?;
            globals.set("__ginger_spawn", f)?;
        }

        // __ginger_clock() -> now
        {
            let shared = self.shared.clone();
            let f = self.lua.create_function(move |_, ()| Ok(shared.borrow().sched.now()))?;
            globals.set("__ginger_clock", f)?;
        }

        // __ginger_log(level, msg)
        {
            let shared = self.shared.clone();
            let f = self.lua.create_function(move |_, (level, msg): (i32, String)| {
                let mut sh = shared.borrow_mut();
                let lvl = match level {
                    0 => Level::Debug,
                    1 => Level::Info,
                    2 => Level::Warn,
                    _ => Level::Error,
                };
                sh.log.push(lvl, &msg);
                let host = sh.host;
                drop(sh);
                host.log(level, &msg);
                Ok(())
            })?;
            globals.set("__ginger_log", f)?;
        }

        // __ginger_set(key, value)
        {
            let shared = self.shared.clone();
            let f = self.lua.create_function(move |_, (key, value): (String, f64)| {
                let mut sh = shared.borrow_mut();
                sh.knobs.insert(key.clone(), value);
                sh.pending_quality.push((key, value));
                Ok(())
            })?;
            globals.set("__ginger_set", f)?;
        }

        // __ginger_get(key) -> value?
        {
            let shared = self.shared.clone();
            let f = self.lua.create_function(move |_, key: String| Ok(shared.borrow().knobs.get(&key).copied()))?;
            globals.set("__ginger_get", f)?;
        }

        // __ginger_on_tick(fn) -> id
        {
            let shared = self.shared.clone();
            let f = self.lua.create_function(move |lua, func: Function| {
                let mut sh = shared.borrow_mut();
                let id = sh.next_cb;
                sh.next_cb += 1;
                let key = lua.create_registry_value(func)?;
                let tag = sh.current_tag.clone();
                sh.tick_cbs.push(TickCb { id, key, tag });
                Ok(id)
            })?;
            globals.set("__ginger_on_tick", f)?;
        }

        // __ginger_off_tick(id)
        {
            let shared = self.shared.clone();
            let f = self.lua.create_function(move |lua, id: u64| {
                let mut sh = shared.borrow_mut();
                if let Some(pos) = sh.tick_cbs.iter().position(|c| c.id == id) {
                    let cb = sh.tick_cbs.remove(pos);
                    let _ = lua.remove_registry_value(cb.key);
                }
                Ok(())
            })?;
            globals.set("__ginger_off_tick", f)?;
        }

        // Build the public `ginger` table.
        let ginger = self.lua.create_table()?;
        ginger.set("version", env!("CARGO_PKG_VERSION"))?;
        {
            let g = globals.clone();
            let log = self.lua.create_function(move |_, (level, msg): (i32, String)| {
                let f: Function = g.get("__ginger_log")?;
                f.call::<()>((level, msg))
            })?;
            ginger.set("log", log)?;
        }
        let perf = self.lua.create_table()?;
        {
            let g_set = globals.clone();
            let g_get = globals.clone();
            let set = self.lua.create_function(move |_, (k, v): (String, f64)| {
                let f: Function = g_set.get("__ginger_set")?;
                f.call::<()>((k, v))
            })?;
            let get = self.lua.create_function(move |_, k: String| {
                let f: Function = g_get.get("__ginger_get")?;
                f.call::<Option<f64>>(k)
            })?;
            perf.set("set", set)?;
            perf.set("get", get)?;
        }
        ginger.set("perf", perf)?;
        {
            let shared = self.shared.clone();
            let stats = self.lua.create_function(move |lua, ()| {
                let sh = shared.borrow();
                let out = sh.gov.output();
                let t = lua.create_table()?;
                t.set("fps", 1000.0 / sh.gov.ewma().max(0.001) as f64)?;
                t.set("frame_ms", sh.gov.ewma() as f64)?;
                t.set("p95_ms", sh.gov.p95() as f64)?;
                t.set("resolution_scale", out.resolution_scale as f64)?;
                t.set("fps_cap", out.fps_cap)?;
                t.set("quality_tier", out.quality_tier)?;
                t.set("tasks", sh.sched.len())?;
                Ok(t)
            })?;
            ginger.set("stats", stats)?;
        }
        {
            let g_on = globals.clone();
            let g_off = globals.clone();
            let on_tick = self.lua.create_function(move |_, f: Function| {
                let nf: Function = g_on.get("__ginger_on_tick")?;
                nf.call::<u64>(f)
            })?;
            let off_tick = self.lua.create_function(move |_, id: u64| {
                let nf: Function = g_off.get("__ginger_off_tick")?;
                nf.call::<()>(id)
            })?;
            ginger.set("on_tick", on_tick)?;
            ginger.set("off_tick", off_tick)?;
        }
        globals.set("ginger", ginger)?;

        // `task` sugar in Luau.
        self.lua.load(PRELUDE).set_name("=prelude").exec()?;
        Ok(())
    }

    /// Create a per-module environment that inherits globals but keeps writes local.
    fn module_env(&self, id: &str, name: &str) -> mlua::Result<Table> {
        let env = self.lua.create_table()?;
        let meta = self.lua.create_table()?;
        meta.set("__index", self.lua.globals())?;
        env.set_metatable(Some(meta));
        let module = self.lua.create_table()?;
        module.set("id", id)?;
        module.set("name", name)?;
        env.set("module", module)?;
        Ok(env)
    }

    fn execute(&mut self, id: &str, name: &str, source: &str) -> mlua::Result<()> {
        let env = self.module_env(id, name)?;
        self.shared.borrow_mut().current_tag = Some(id.to_string());
        let result = self.lua.load(source).set_name(format!("={id}")).set_environment(env).exec();
        self.shared.borrow_mut().current_tag = None;
        match &result {
            Ok(()) => self.shared.borrow_mut().log.push(Level::Info, &format!("module '{id}' loaded")),
            Err(e) => {
                self.shared.borrow_mut().errors += 1;
                self.shared.borrow_mut().log.push(Level::Error, &format!("module '{id}': {e}"));
            }
        }
        result
    }

    pub fn load_module(&mut self, manifest_json: &str, source: &str) -> Result<(), String> {
        let manifest = ModuleManifest::from_json(manifest_json)?;
        manifest.validate()?;
        if self.reg.get(&manifest.id).is_none() {
            self.reg.insert(manifest.clone(), source.to_string())?;
        } else if let Some(m) = self.reg.get_mut(&manifest.id) {
            m.source = source.to_string();
            m.manifest = manifest.clone();
        }
        self.shared.borrow_mut().modules_enabled = self.reg.enabled_count() as u32;
        if manifest.default_enabled {
            self.enable_module(&manifest.id);
        }
        Ok(())
    }

    pub fn enable_module(&mut self, id: &str) {
        let Some(module) = self.reg.get(id) else {
            self.shared.borrow_mut().log.push(Level::Warn, &format!("unknown module '{id}'"));
            return;
        };
        let (source, name) = (module.source.clone(), module.manifest.name.clone());
        let _ = self.reg.set_enabled(id, true);
        self.shared.borrow_mut().modules_enabled = self.reg.enabled_count() as u32;
        let _ = self.execute(id, &name, &source);
    }

    pub fn disable_module(&mut self, id: &str) {
        let _ = self.reg.set_enabled(id, false);
        let taken = self.shared.borrow_mut().sched.take_tag(id);
        for t in taken {
            let _ = self.lua.remove_registry_value(t.key);
        }
        let cbs = {
            let mut sh = self.shared.borrow_mut();
            let mut keep = Vec::new();
            let mut removed = Vec::new();
            for cb in std::mem::take(&mut sh.tick_cbs) {
                if cb.tag.as_deref() == Some(id) {
                    removed.push(cb);
                } else {
                    keep.push(cb);
                }
            }
            sh.tick_cbs = keep;
            removed
        };
        for cb in cbs {
            let _ = self.lua.remove_registry_value(cb.key);
        }
        self.shared.borrow_mut().modules_enabled = self.reg.enabled_count() as u32;
        self.shared.borrow_mut().log.push(Level::Info, &format!("module '{id}' disabled"));
    }

    pub fn run_script(&mut self, name: &str, source: &str) -> Result<(), String> {
        let env = self.module_env("__adhoc", name).map_err(|e| e.to_string())?;
        self.shared.borrow_mut().current_tag = Some("__adhoc".to_string());
        let res = self.lua.load(source).set_name(format!("={name}")).set_environment(env).exec();
        self.shared.borrow_mut().current_tag = None;
        match res {
            Ok(()) => {
                self.shared.borrow_mut().log.push(Level::Info, &format!("ran '{name}'"));
                Ok(())
            }
            Err(e) => {
                self.shared.borrow_mut().errors += 1;
                self.shared.borrow_mut().log.push(Level::Error, &format!("script '{name}': {e}"));
                Err(e.to_string())
            }
        }
    }

    pub fn reload(&mut self) {
        let tasks = self.shared.borrow_mut().sched.take_all();
        for t in tasks {
            let _ = self.lua.remove_registry_value(t.key);
        }
        let cbs: Vec<TickCb> = {
            let mut sh = self.shared.borrow_mut();
            std::mem::take(&mut sh.tick_cbs)
        };
        for cb in cbs {
            let _ = self.lua.remove_registry_value(cb.key);
        }
        let enabled: Vec<(String, String, String)> =
            self.reg.enabled().map(|m| (m.manifest.id.clone(), m.manifest.name.clone(), m.source.clone())).collect();
        for (id, name, src) in enabled {
            let _ = self.execute(&id, &name, &src);
        }
        self.shared.borrow_mut().log.push(Level::Info, "reloaded modules");
    }

    pub fn set_target_fps(&mut self, fps: u32) {
        self.settings.target_fps = fps.clamp(30, 240);
        self.shared.borrow_mut().gov.set_target_fps(self.settings.target_fps);
    }

    fn apply_local(&mut self, key: &str, value: f64) {
        match key {
            "target_fps" | "fps_cap" => self.set_target_fps(value as u32),
            "render_scale" | "resolution_scale" => {
                self.settings.render_scale = (value as f32).clamp(0.35, 1.0);
                // An explicit scale is a manual override; adaptive scaling resumes
                // only when the UI (or a module) turns it back on.
                self.settings.adaptive_scale = false;
            }
            "quality_tier" => {
                self.settings.quality_tier = (value as u8).min(3);
                self.settings.quality_lock = true;
            }
            "quality_lock" => self.settings.quality_lock = value != 0.0,
            "auto_quality" => self.settings.quality_lock = value == 0.0,
            "budget_ms" => self.settings.budget_ms = value.clamp(0.5, 16.0),
            "thermal_guard" => self.settings.thermal_guard = value != 0.0,
            "shaders" => self.settings.shaders = value != 0.0,
            "adaptive_scale" => self.settings.adaptive_scale = value != 0.0,
            "unlock_fps" => self.settings.unlock_fps = value != 0.0,
            _ => {}
        }
    }

    pub fn apply_setting(&mut self, key: &str, value: f64) {
        self.apply_local(key, value);
        let mut sh = self.shared.borrow_mut();
        sh.knobs.insert(key.to_string(), value);
        sh.pending_quality.push((key.to_string(), value));
    }

    pub fn report_frame(&mut self, frame_ms: f64, thermal: i32) {
        self.frames += 1;
        if frame_ms.is_finite() && frame_ms > 0.0 {
            if self.frame_hist.len() >= 180 {
                self.frame_hist.pop_front();
            }
            self.frame_hist.push_back(frame_ms as f32);
        }
        let thermal = if self.settings.thermal_guard { thermal } else { 0 };
        self.shared.borrow_mut().gov.report_frame(frame_ms as f32, thermal);
    }

    pub fn set_thermal(&mut self, thermal: i32) {
        let thermal = if self.settings.thermal_guard { thermal } else { 0 };
        self.shared.borrow_mut().gov.set_thermal(thermal);
    }

    /// Account for frame reports coalesced by the ABI inbox.
    pub fn note_frames(&mut self, n: u64) {
        self.frames = self.frames.saturating_add(n);
    }

    pub fn frames_snapshot(&self) -> Vec<f32> {
        self.frame_hist.iter().copied().collect()
    }

    fn drain_commands(&mut self) {
        for cmd in self.queue.drain() {
            match cmd {
                Command::RunScript { name, source } => {
                    let _ = self.run_script(&name, &source);
                }
                Command::SetModule { id, enabled } => {
                    if enabled {
                        self.enable_module(&id);
                    } else {
                        self.disable_module(&id);
                    }
                }
                Command::LoadModule { manifest, source } => {
                    let _ = self.load_module(&manifest, &source);
                }
                Command::UnloadModule { id } => {
                    self.disable_module(&id);
                    self.reg.remove(&id);
                }
                Command::Reload => self.reload(),
                Command::SetTargetFps(fps) => self.set_target_fps(fps),
                Command::ApplySetting { key, value } => self.apply_setting(&key, value),
                Command::InjectPayload { path } => {
                    let ok = self.shared.borrow().host.inject_payload(&path);
                    self.shared.borrow_mut().log.push(
                        if ok { Level::Info } else { Level::Warn },
                        &format!("inject payload '{path}': {}", if ok { "ok" } else { "unavailable" }),
                    );
                }
                Command::ClearLog => {
                    let mut sh = self.shared.borrow_mut();
                    sh.log = LogRing::new(2048);
                }
            }
        }
    }

    fn run_tasks(&mut self) -> u32 {
        let budget = self.settings.budget_ms;
        let start = Instant::now();
        let mut ran = 0u32;
        loop {
            let task = self.shared.borrow_mut().sched.pop_due();
            let Some(task) = task else { break };
            if start.elapsed().as_secs_f64() * 1000.0 > budget {
                self.shared.borrow_mut().sched.requeue(task, 0.0);
                break;
            }
            ran += 1;
            self.shared.borrow_mut().current_tag = task.tag.clone();
            let thread = match self.lua.registry_value::<mlua::Thread>(&task.key) {
                Ok(t) => t,
                Err(_) => continue,
            };
            let res = thread.resume::<Value>(());
            self.shared.borrow_mut().current_tag = None;
            match res {
                Ok(v) => {
                    let finished = matches!(thread.status(), mlua::ThreadStatus::Finished);
                    if finished {
                        let _ = self.lua.remove_registry_value(task.key);
                    } else {
                        let wait = match v {
                            Value::Number(n) => n,
                            _ => 0.0,
                        };
                        self.shared.borrow_mut().sched.requeue(task, wait);
                    }
                }
                Err(e) => {
                    self.shared.borrow_mut().errors += 1;
                    self.shared.borrow_mut().log.push(Level::Error, &format!("task: {e}"));
                    let _ = self.lua.remove_registry_value(task.key);
                }
            }
        }
        ran
    }

    fn run_tick_callbacks(&mut self, dt: f64) {
        let cbs: Vec<(Function, Option<String>)> = {
            let sh = self.shared.borrow();
            sh.tick_cbs
                .iter()
                .filter_map(|c| self.lua.registry_value::<Function>(&c.key).ok().map(|f| (f, c.tag.clone())))
                .collect()
        };
        for (f, tag) in cbs {
            self.shared.borrow_mut().current_tag = tag;
            if let Err(e) = f.call::<()>(dt) {
                self.shared.borrow_mut().errors += 1;
                self.shared.borrow_mut().log.push(Level::Error, &format!("on_tick: {e}"));
            }
            self.shared.borrow_mut().current_tag = None;
        }
    }

    pub fn tick(&mut self, dt: f64) -> u32 {
        self.shared.borrow_mut().sched.advance(dt);
        self.drain_commands();
        let ran = self.run_tasks();
        self.run_tick_callbacks(dt);

        // Apply knobs set from Luau (or JNI) before stepping the governor, so a
        // `ginger.perf.set` this tick is visible to the controller this tick.
        let pending: Vec<(String, f64)> = std::mem::take(&mut self.shared.borrow_mut().pending_quality);
        let host = self.shared.borrow().host;
        for (k, v) in pending {
            self.apply_local(&k, v);
            host.apply_quality(&k, v);
        }

        let mut out = self.shared.borrow_mut().gov.step();
        if self.settings.quality_lock {
            out.quality_tier = self.settings.quality_tier.min(3);
            self.shared.borrow_mut().gov.set_output_quality(out.quality_tier);
        }
        if self.settings.adaptive_scale {
            self.shared.borrow_mut().knobs.insert("render_scale".into(), out.resolution_scale as f64);
        } else {
            self.shared.borrow_mut().gov.set_scale(self.settings.render_scale);
            out.resolution_scale = self.settings.render_scale;
        }
        host.apply_quality("render_scale", out.resolution_scale as f64);
        host.apply_quality("fps_cap", out.fps_cap as f64);
        host.apply_quality("quality_tier", out.quality_tier as f64);

        self.ticks += 1;
        ran
    }

    pub fn output(&self) -> GovernorOutput {
        self.shared.borrow().gov.output()
    }

    pub fn stats(&self) -> StatsData {
        let sh = self.shared.borrow();
        let out = sh.gov.output();
        StatsData {
            tasks: sh.sched.len() as u32,
            ticks: self.ticks,
            frames: self.frames,
            frame_ms: sh.gov.ewma() as f64,
            p95_ms: sh.gov.p95() as f64,
            fps: 1000.0 / sh.gov.ewma().max(0.001) as f64,
            resolution_scale: out.resolution_scale,
            fps_cap: out.fps_cap,
            quality_tier: out.quality_tier as u32,
            thermal: sh.gov.thermal(),
            modules_enabled: sh.modules_enabled,
            errors: sh.errors,
            budget_ms: self.settings.budget_ms,
        }
    }

    pub fn log_snapshot(&self) -> String {
        self.shared.borrow().log.snapshot()
    }

    pub fn modules_json(&self) -> String {
        self.reg.to_json()
    }

    pub fn uptime(&self) -> f64 {
        self.started.elapsed().as_secs_f64()
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn vm() -> Vm {
        Vm::new(Queue::new(), HostOps::default()).unwrap()
    }

    #[test]
    fn runs_a_simple_script() {
        let mut v = vm();
        assert!(v.run_script("hello", "x = 1 + 1").is_ok());
    }

    #[test]
    fn task_wait_resumes_after_time() {
        let mut v = vm();
        v.run_script(
            "waiter",
            r#"
            local log = {}
            task.spawn(function()
                task.wait(0.5)
                ginger.perf.set("waited", 1)
            end)
        "#,
        )
        .unwrap();
        assert!(v.stats().tasks >= 1);
        // tick under 0.5s: task should still be pending
        v.tick(0.1);
        assert!(v.shared.borrow().knobs.get("waited").is_none());
        v.tick(0.5);
        assert_eq!(v.shared.borrow().knobs.get("waited").copied(), Some(1.0));
    }

    #[test]
    fn module_enable_disable_scopes_tasks() {
        let mut v = vm();
        let manifest = r#"{"id":"loop","name":"Loop","default_enabled":true}"#;
        v.load_module(
            manifest,
            r#"
            task.spawn(function()
                while true do task.wait(0.016) end
            end)
        "#,
        )
        .unwrap();
        v.tick(0.05);
        assert!(v.shared.borrow().sched.has_tag("loop"));
        v.disable_module("loop");
        assert!(!v.shared.borrow().sched.has_tag("loop"));
    }

    #[test]
    fn commands_flow_through_queue() {
        let q = Queue::new();
        let mut v = Vm::new(q.clone(), HostOps::default()).unwrap();
        q.post(Command::SetTargetFps(144));
        v.tick(0.016);
        assert_eq!(v.stats().fps_cap, 144);
    }

    #[test]
    fn governor_drops_scale_under_load() {
        let mut v = vm();
        v.set_target_fps(120);
        for _ in 0..60 {
            v.report_frame(25.0, 0);
            v.tick(0.016);
        }
        assert!(v.stats().resolution_scale < 1.0);
    }

    #[test]
    fn stats_are_sane() {
        let v = vm();
        let s = v.stats();
        assert!(s.resolution_scale > 0.0 && s.resolution_scale <= 1.0);
        assert!(s.fps_cap >= 30);
    }

    #[test]
    fn luau_perf_set_reaches_governor_and_stats() {
        let mut v = vm();
        v.run_script("cap", "ginger.perf.set('fps_cap', 144)").unwrap();
        v.tick(1.0 / 60.0);
        assert_eq!(v.stats().fps_cap, 144);

        v.run_script("scale", "ginger.perf.set('render_scale', 0.62)").unwrap();
        v.tick(1.0 / 60.0);
        let s = v.stats();
        assert!((s.resolution_scale - 0.62).abs() < 0.02, "scale was {}", s.resolution_scale);
    }

    #[test]
    fn manual_quality_tier_wins_over_governor() {
        let mut v = vm();
        v.apply_setting("quality_tier", 0.0);
        for _ in 0..40 {
            v.report_frame(16.0, 0);
            v.tick(1.0 / 60.0);
        }
        assert_eq!(v.stats().quality_tier, 0);

        v.apply_setting("auto_quality", 1.0);
        v.tick(1.0 / 60.0);
        assert!(v.stats().quality_tier > 0);
    }

    #[test]
    fn thermal_guard_off_keeps_scale_up() {
        let mut v = vm();
        v.apply_setting("thermal_guard", 0.0);
        for _ in 0..40 {
            v.report_frame(16.0, 3);
            v.tick(1.0 / 60.0);
        }
        assert!(v.stats().resolution_scale > 0.9, "scale {}", v.stats().resolution_scale);
    }
}
