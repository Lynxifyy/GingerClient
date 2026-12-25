//! Server/client play mode.
//!
//! Roblox separates execution by side: a `Script` runs on the server, a
//! `LocalScript` runs on the client's copy of the world, and `RemoteEvent` is the
//! only way a call crosses between them. Ginger Studio mirrors that split so a
//! project behaves the same way here as it does in Roblox:
//!
//! * the **server** owns the authoritative document and runs every `Script`;
//! * the **client** gets a replicated copy (no `ServerScriptService`, no
//!   `ServerStorage`, no server `Script` source) and runs `LocalScript`s;
//! * writes made on the client never reach the server document;
//! * `RemoteEvent:FireServer` is delivered to `OnServerEvent` on the next server
//!   tick, and `FireAllClients` / `FireClient` back to `OnClientEvent`.
//!
//! Both sides run on a scheduler so `task.wait`, `task.spawn`, `task.delay` and
//! `RunService.Heartbeat` behave like they do in a real place, and each side has
//! an instruction budget per tick so a runaway loop cannot lock up a phone.

use crate::luau::{install_base, make_with};
use crate::model::Document;
use mlua::{
    Error, Function, Lua, Result as LuaResult, Table, Thread, ThreadStatus, Value, Variadic,
    VmState,
};
use std::cell::{Cell, RefCell};
use std::collections::{HashMap, HashSet};
use std::rc::Rc;

/// Interrupt callbacks allowed per side per tick. Luau calls the interrupt hook
/// every few thousand instructions, so this bounds a tick at a few million
/// instructions: enough for real scripts, far too little for `while true do end`.
const INTERRUPT_BUDGET: u64 = 20_000;
const MAX_LOG: usize = 400;

#[derive(Clone, Copy, PartialEq, Eq, Debug)]
pub(crate) enum Side {
    Editor,
    Server,
    Client,
}

impl Side {
    fn tag(self) -> &'static str {
        match self {
            Side::Server => "[server] ",
            Side::Client => "[client] ",
            Side::Editor => "",
        }
    }
}

/// Values that cross the client/server boundary. Instances and functions are
/// deliberately not transferable, the same way Roblox rejects them.
#[derive(Clone, Debug, PartialEq)]
pub(crate) enum Wire {
    Nil,
    Bool(bool),
    Num(f64),
    Str(String),
    Table(Vec<(String, Wire)>),
}

pub(crate) fn to_wire(value: &Value) -> Wire {
    match value {
        Value::Nil => Wire::Nil,
        Value::Boolean(v) => Wire::Bool(*v),
        Value::Integer(v) => Wire::Num(*v as f64),
        Value::Number(v) => Wire::Num(*v),
        Value::String(v) => Wire::Str(v.to_str().map(|s| s.to_string()).unwrap_or_default()),
        Value::Table(t) => {
            let mut out = Vec::new();
            for pair in t.clone().pairs::<Value, Value>().flatten() {
                let key = match pair.0 {
                    Value::String(s) => s.to_str().map(|s| s.to_string()).unwrap_or_default(),
                    Value::Integer(i) => i.to_string(),
                    Value::Number(n) => n.to_string(),
                    _ => continue,
                };
                out.push((key, to_wire(&pair.1)));
            }
            Wire::Table(out)
        }
        _ => Wire::Nil,
    }
}

pub(crate) fn from_wire(lua: &Lua, wire: &Wire) -> LuaResult<Value> {
    Ok(match wire {
        Wire::Nil => Value::Nil,
        Wire::Bool(v) => Value::Boolean(*v),
        Wire::Num(v) => Value::Number(*v),
        Wire::Str(v) => Value::String(lua.create_string(v)?),
        Wire::Table(entries) => {
            let t = lua.create_table()?;
            for (k, v) in entries {
                t.set(k.as_str(), from_wire(lua, v)?)?;
            }
            Value::Table(t)
        }
    })
}

type Handlers = Rc<RefCell<Vec<Option<Function>>>>;

/// Queues and handlers shared by both sides of one play session.
pub(crate) struct Bus {
    pub client_to_server: RefCell<Vec<(u64, Vec<Wire>)>>,
    pub server_to_client: RefCell<Vec<(u64, Vec<Wire>)>>,
    server_handlers: RefCell<HashMap<u64, Handlers>>,
    client_handlers: RefCell<HashMap<u64, Handlers>>,
}

impl Bus {
    pub(crate) fn new() -> Rc<Bus> {
        Rc::new(Bus {
            client_to_server: RefCell::new(Vec::new()),
            server_to_client: RefCell::new(Vec::new()),
            server_handlers: RefCell::new(HashMap::new()),
            client_handlers: RefCell::new(HashMap::new()),
        })
    }

    pub(crate) fn server_handler(&self, id: u64) -> Handlers {
        self.server_handlers
            .borrow_mut()
            .entry(id)
            .or_default()
            .clone()
    }

    pub(crate) fn client_handler(&self, id: u64) -> Handlers {
        self.client_handlers
            .borrow_mut()
            .entry(id)
            .or_default()
            .clone()
    }
}

struct Task {
    due: f64,
    thread: Thread,
    args: Vec<Value>,
    script: Option<u64>,
}

/// One side of the session: its own Luau state, document, scheduler and budget.
struct Runtime {
    lua: Lua,
    doc: Rc<RefCell<Document>>,
    log: Rc<RefCell<Vec<String>>>,
    bus: Rc<Bus>,
    side: Side,
    tasks: Rc<RefCell<Vec<Task>>>,
    clock: Rc<Cell<f64>>,
    budget: Rc<Cell<u64>>,
    wait_hint: Rc<Cell<f64>>,
    heartbeat: Rc<RefCell<Vec<Option<Function>>>>,
    stepped: Rc<RefCell<Vec<Option<Function>>>>,
}

impl Runtime {
    fn new(
        doc: Rc<RefCell<Document>>,
        log: Rc<RefCell<Vec<String>>>,
        bus: Rc<Bus>,
        side: Side,
    ) -> LuaResult<Runtime> {
        let lua = Lua::new();
        install_base(&lua, &doc, &log, side, Some(bus.clone()))?;

        let tasks: Rc<RefCell<Vec<Task>>> = Rc::new(RefCell::new(Vec::new()));
        let clock = Rc::new(Cell::new(0.0));
        let budget = Rc::new(Cell::new(INTERRUPT_BUDGET));
        let wait_hint = Rc::new(Cell::new(0.0));
        let heartbeat: Rc<RefCell<Vec<Option<Function>>>> = Rc::new(RefCell::new(Vec::new()));
        let stepped: Rc<RefCell<Vec<Option<Function>>>> = Rc::new(RefCell::new(Vec::new()));

        // A runaway script must not freeze the editor, so the VM is interrupted
        // once the tick's budget is spent and the offending thread is dropped.
        {
            let budget = budget.clone();
            lua.set_interrupt(move |_| {
                let left = budget.get();
                if left == 0 {
                    return Ok(VmState::Continue);
                }
                if left == 1 {
                    budget.set(0);
                    return Err(Error::runtime(
                        "script exceeded its per-tick budget (endless loop?)",
                    ));
                }
                budget.set(left - 1);
                Ok(VmState::Continue)
            });
        }

        let g = lua.globals();

        // task.* on top of coroutine.yield, driven by this side's scheduler.
        {
            let t = tasks.clone();
            let c = clock.clone();
            g.set(
                "__spawn",
                lua.create_function(move |lua, (f, args): (Function, Variadic<Value>)| {
                    let thread = lua.create_thread(f)?;
                    t.borrow_mut().push(Task {
                        due: c.get(),
                        thread,
                        args: args.to_vec(),
                        script: None,
                    });
                    Ok(())
                })?,
            )?;
            let t = tasks.clone();
            let c = clock.clone();
            g.set(
                "__spawn_delay",
                lua.create_function(
                    move |lua, (delay, f, args): (f64, Function, Variadic<Value>)| {
                        let thread = lua.create_thread(f)?;
                        t.borrow_mut().push(Task {
                            due: c.get() + delay.max(0.0),
                            thread,
                            args: args.to_vec(),
                            script: None,
                        });
                        Ok(())
                    },
                )?,
            )?;
            let t = tasks.clone();
            g.set(
                "__cancel",
                lua.create_function(move |_, thread: Thread| {
                    t.borrow_mut().retain(|task| task.thread != thread);
                    Ok(())
                })?,
            )?;
            let hint = wait_hint.clone();
            g.set(
                "__wait_request",
                lua.create_function(move |_, seconds: Option<f64>| {
                    hint.set(seconds.unwrap_or(0.0).max(0.0));
                    Ok(())
                })?,
            )?;
            lua.load(
                r#"
task = {
    spawn = function(fn, ...) __spawn(fn, ...) end,
    defer = function(fn, ...) __spawn(fn, ...) end,
    delay = function(t, fn, ...) __spawn_delay(t, fn, ...) end,
    wait = function(t) __wait_request(t) coroutine.yield() end,
    cancel = function(thread) __cancel(thread) end,
}
wait = task.wait
"#,
            )
            .set_name("task")
            .exec()?;
        }

        // RunService with Heartbeat / Stepped signals.
        {
            let rs = lua.create_table()?;
            rs.set(
                "Heartbeat",
                Value::UserData(lua.create_userdata(crate::luau::SignalRef {
                    handlers: heartbeat.clone(),
                })?),
            )?;
            rs.set(
                "Stepped",
                Value::UserData(lua.create_userdata(crate::luau::SignalRef {
                    handlers: stepped.clone(),
                })?),
            )?;
            g.set("RunService", rs.clone())?;
            let game: Table = g.get("game")?;
            let old: Function = game.get("GetService")?;
            game.set(
                "GetService",
                lua.create_function(move |_lua, (this, name): (Value, String)| {
                    if name == "RunService" {
                        return Ok(Value::Table(rs.clone()));
                    }
                    old.call::<Value>((this, name))
                })?,
            )?;
        }

        // require() for ModuleScripts, cached per side like Roblox.
        {
            g.set(
                "__id",
                lua.create_function(move |_, ud: mlua::AnyUserData| {
                    Ok(ud.borrow::<crate::luau::InstanceRef>()?.id)
                })?,
            )?;
            let doc_ref2 = doc.clone();
            g.set(
                "__source",
                lua.create_function(move |lua, ud: mlua::AnyUserData| {
                    let id = ud.borrow::<crate::luau::InstanceRef>()?.id;
                    let doc = doc_ref2.borrow();
                    match doc.instances.get(&id) {
                        Some(inst) if inst.class == "ModuleScript" => {
                            Ok(Value::String(lua.create_string(&inst.source)?))
                        }
                        _ => Ok(Value::Nil),
                    }
                })?,
            )?;
            g.set(
                "__compile",
                lua.create_function(move |lua, (source, name): (String, String)| {
                    lua.load(&source).set_name(name).into_function()
                })?,
            )?;
            g.set("__modules", lua.create_table()?)?;
            lua.load(
                r#"
function require(target)
    local id = __id(target)
    local cached = __modules[id]
    if cached ~= nil then return cached end
    local src = __source(target)
    if src == nil then error("require: not a ModuleScript", 2) end
    local fn = __compile(src, tostring(target))
    local prev = script
    script = target
    local ok, value = pcall(fn)
    script = prev
    if not ok then error(value, 0) end
    __modules[id] = value == nil and true or value
    return value
end
"#,
            )
            .set_name("require")
            .exec()?;
        }

        Ok(Runtime {
            lua,
            doc,
            log,
            bus,
            side,
            tasks,
            clock,
            budget,
            wait_hint,
            heartbeat,
            stepped,
        })
    }

    fn note(&self, line: String) {
        let mut log = self.log.borrow_mut();
        if log.len() >= MAX_LOG {
            log.remove(0);
        }
        log.push(line);
    }

    fn bind_script(&self, id: u64) {
        if let Ok(ud) = make_with(&self.lua, id, &self.doc, self.side, Some(self.bus.clone())) {
            let _ = self.lua.globals().set("script", Value::UserData(ud));
        }
    }

    /// Queue a script instance to run. The chunk captures `script` in a local on
    /// its first instruction, so a later resume of another script cannot change
    /// what this one sees.
    fn spawn_script(&self, id: u64) {
        let (source, name) = {
            let doc = self.doc.borrow();
            match doc.instances.get(&id) {
                Some(inst) => (inst.source.clone(), inst.name.clone()),
                None => return,
            }
        };
        if source.trim().is_empty() {
            return;
        }
        let body = format!("local script = script\n{source}");
        let function = match self.lua.load(&body).set_name(name.clone()).into_function() {
            Ok(f) => f,
            Err(e) => {
                self.note(format!("[error] {name}: {e}"));
                return;
            }
        };
        let thread = match self.lua.create_thread(function) {
            Ok(t) => t,
            Err(e) => {
                self.note(format!("[error] {name}: {e}"));
                return;
            }
        };
        self.tasks.borrow_mut().push(Task {
            due: self.clock.get(),
            thread,
            args: Vec::new(),
            script: Some(id),
        });
    }

    fn resume(&self, task: &Task) {
        if let Some(id) = task.script {
            self.bind_script(id);
        }
        let name = task
            .script
            .and_then(|id| self.doc.borrow().instances.get(&id).map(|i| i.name.clone()))
            .unwrap_or_else(|| "thread".into());
        let result = task
            .thread
            .resume::<mlua::MultiValue>(Variadic::from(task.args.clone()));
        match result {
            Ok(_) if task.thread.status() == ThreadStatus::Resumable => {
                // Yielded: task.wait asked for a delay, anything else resumes next tick.
                let delay = self.wait_hint.replace(0.0);
                self.tasks.borrow_mut().push(Task {
                    due: self.clock.get() + delay,
                    thread: task.thread.clone(),
                    args: Vec::new(),
                    script: task.script,
                });
            }
            Ok(_) => {}
            Err(e) => {
                self.note(format!("[error] {name}: {e}"));
            }
        }
    }

    fn fire(&self, handlers: &Rc<RefCell<Vec<Option<Function>>>>, args: Vec<Value>) {
        let list: Vec<Function> = handlers.borrow().iter().flatten().cloned().collect();
        for handler in list {
            if let Err(e) = handler.call::<()>(Variadic::from(args.clone())) {
                self.note(format!("[error] handler: {e}"));
            }
        }
    }

    fn step(&self, dt: f64) {
        self.clock.set(self.clock.get() + dt);
        self.budget.set(INTERRUPT_BUDGET);

        for (handlers, args) in [
            (&self.heartbeat, vec![Value::Number(dt)]),
            (
                &self.stepped,
                vec![Value::Number(self.clock.get()), Value::Number(dt)],
            ),
        ] {
            self.fire(handlers, args);
        }

        // Resume everything that is due, including tasks spawned by this step.
        let mut guard = 0;
        loop {
            let now = self.clock.get();
            let mut due: Vec<Task> = Vec::new();
            {
                let mut tasks = self.tasks.borrow_mut();
                let mut i = 0;
                while i < tasks.len() {
                    if tasks[i].due <= now {
                        due.push(tasks.remove(i));
                    } else {
                        i += 1;
                    }
                }
            }
            if due.is_empty() {
                break;
            }
            for task in due {
                self.resume(&task);
            }
            guard += 1;
            if guard > 64 {
                self.note("[warn] task storm: stopping this tick".into());
                break;
            }
        }
    }
}

/// Report returned to the UI after a tick.
pub struct StepReport {
    pub logs: Vec<String>,
    pub tree: String,
}

/// A running play session: server, client, replication and the event bus.
pub struct Play {
    server: Runtime,
    client: Runtime,
    server_doc: Rc<RefCell<Document>>,
    client_doc: Rc<RefCell<Document>>,
    bus: Rc<Bus>,
    map: HashMap<u64, u64>,
    playergui: Option<u64>,
    pub server_scripts: Vec<String>,
    pub client_scripts: Vec<String>,
}

fn class_of(doc: &Document, id: u64) -> String {
    doc.instances
        .get(&id)
        .map(|i| i.class.clone())
        .unwrap_or_default()
}

fn under(doc: &Document, mut id: u64, class: &str) -> bool {
    loop {
        let Some(inst) = doc.instances.get(&id) else {
            return false;
        };
        if inst.class == class {
            return true;
        }
        match inst.parent {
            Some(p) => id = p,
            None => return false,
        }
    }
}

impl Play {
    /// Take ownership of a document and start both sides.
    pub fn start(doc: Document) -> LuaResult<Play> {
        let server_doc = Rc::new(RefCell::new(doc));
        {
            let mut d = server_doc.borrow_mut();
            let players = d.service("Players");
            let has_player = d.instances.values().any(|i| i.class == "Player");
            if !has_player {
                if let Some(parent) = players {
                    let id = d.create_internal("Player", Some(parent));
                    if let Some(inst) = d.instances.get_mut(&id) {
                        inst.name = "Player1".into();
                    }
                }
            }
        }

        // The client starts from a copy of the world with everything it must never
        // see removed. Keeping the ids identical means the globals bound on the
        // client (`workspace`, `game:GetService(...)`) address the replicated tree
        // rather than a second set of services.
        let client_doc = Rc::new(RefCell::new({
            let mut d = server_doc.borrow().clone();
            for service in ["ServerScriptService", "ServerStorage"] {
                if let Some(id) = d.service(service) {
                    d.delete_direct(id);
                }
            }
            let scripts: Vec<u64> = d
                .instances
                .values()
                .filter(|i| i.class == "Script")
                .map(|i| i.id)
                .collect();
            for id in scripts {
                d.delete_direct(id);
            }
            d
        }));

        let identity: HashMap<u64, u64> = client_doc
            .borrow()
            .instances
            .keys()
            .map(|id| (*id, *id))
            .collect();
        let bus = Bus::new();
        let server_log: Rc<RefCell<Vec<String>>> = Rc::new(RefCell::new(Vec::new()));
        let client_log: Rc<RefCell<Vec<String>>> = Rc::new(RefCell::new(Vec::new()));

        let server = Runtime::new(server_doc.clone(), server_log, bus.clone(), Side::Server)?;
        let client = Runtime::new(client_doc.clone(), client_log, bus.clone(), Side::Client)?;

        let mut play = Play {
            server,
            client,
            server_doc,
            client_doc,
            bus,
            map: identity,
            playergui: None,
            server_scripts: Vec::new(),
            client_scripts: Vec::new(),
        };

        // Server scripts: every Script that is not under StarterGui (those are
        // copied to the player and never run on the server).
        let server_ids: Vec<u64> = {
            let doc = play.server_doc.borrow();
            let mut ids: Vec<u64> = doc
                .instances
                .values()
                .filter(|i| i.class == "Script")
                .filter(|i| !under(&doc, i.id, "StarterGui"))
                .map(|i| i.id)
                .collect();
            ids.sort_unstable();
            ids
        };
        play.server_scripts = server_ids
            .iter()
            .filter_map(|id| {
                play.server_doc
                    .borrow()
                    .instances
                    .get(id)
                    .map(|i| i.name.clone())
            })
            .collect();
        for id in server_ids {
            play.server.spawn_script(id);
        }
        play.server.step(0.0);
        play.replicate();

        // PlayerGui is where StarterGui's LocalScripts land on the client, so it
        // has to exist before the first replication that carries them over.
        play.playergui = {
            let mut d = play.client_doc.borrow_mut();
            let player = d
                .instances
                .values()
                .find(|i| i.class == "Player")
                .map(|i| i.id);
            match player {
                Some(p) => {
                    let id = d.create_internal("PlayerGui", Some(p));
                    if let Some(inst) = d.instances.get_mut(&id) {
                        inst.name = "PlayerGui".into();
                    }
                    Some(id)
                }
                None => None,
            }
        };
        play.replicate();

        let client_ids: Vec<u64> = {
            let doc = play.client_doc.borrow();
            let mut ids: Vec<u64> = doc
                .instances
                .values()
                .filter(|i| i.class == "LocalScript")
                .map(|i| i.id)
                .collect();
            ids.sort_unstable();
            ids
        };
        play.client_scripts = client_ids
            .iter()
            .filter_map(|id| {
                play.client_doc
                    .borrow()
                    .instances
                    .get(id)
                    .map(|i| i.name.clone())
            })
            .collect();
        for id in client_ids {
            play.client.spawn_script(id);
        }
        play.client.step(0.0);
        Ok(play)
    }

    /// Copy the server's world to the client, skipping what a player must not
    /// see: server scripts and their source, ServerScriptService, ServerStorage.
    fn replicate(&mut self) {
        let visible: Vec<u64> = {
            let doc = self.server_doc.borrow();
            let mut out = Vec::new();
            fn walk(doc: &Document, id: u64, out: &mut Vec<u64>) {
                for child in doc.children(id) {
                    let class = class_of(doc, child);
                    if class == "ServerScriptService" || class == "ServerStorage" {
                        continue;
                    }
                    if class == "Script" {
                        continue;
                    }
                    out.push(child);
                    walk(doc, child, out);
                }
            }
            walk(&doc, doc.root, &mut out);
            out
        };

        let playergui = self.playergui;
        {
            let server = self.server_doc.borrow();
            let mut client = self.client_doc.borrow_mut();
            let mut fresh = HashSet::new();
            for sid in &visible {
                let Some(inst) = server.instances.get(sid) else {
                    continue;
                };
                let parent_is_starter = inst
                    .parent
                    .map(|p| under(&server, p, "StarterGui"))
                    .unwrap_or(false);
                let target_parent = if parent_is_starter {
                    playergui
                } else {
                    inst.parent.and_then(|p| self.map.get(&p).copied())
                };
                let cid = match self.map.get(sid).copied() {
                    Some(cid) if client.instances.contains_key(&cid) => cid,
                    _ => {
                        let cid = client.create_internal(&inst.class, None);
                        self.map.insert(*sid, cid);
                        cid
                    }
                };
                fresh.insert(cid);
                let source = if matches!(inst.class.as_str(), "LocalScript" | "ModuleScript") {
                    inst.source.clone()
                } else {
                    String::new()
                };
                if let Some(target) = client.instances.get_mut(&cid) {
                    target.class = inst.class.clone();
                    target.name = inst.name.clone();
                    target.parent = target_parent.or(target.parent);
                    target.props = inst.props.clone();
                    target.source = source;
                }
            }
            // Anything that no longer exists on the server disappears for the client.
            let stale: Vec<u64> = self
                .map
                .iter()
                .filter(|(_, cid)| !fresh.contains(*cid))
                .map(|(sid, _)| *sid)
                .collect();
            for sid in stale {
                if let Some(cid) = self.map.remove(&sid) {
                    if Some(cid) != playergui {
                        client.delete_direct(cid);
                    }
                }
            }
        }
    }

    fn player_ud(&self) -> Option<Value> {
        let doc = self.server_doc.borrow();
        let id = doc
            .instances
            .values()
            .find(|i| i.class == "Player")
            .map(|i| i.id)?;
        let ud = make_with(
            &self.server.lua,
            id,
            &self.server_doc,
            Side::Server,
            Some(self.bus.clone()),
        )
        .ok()?;
        Some(Value::UserData(ud))
    }

    /// One tick: server scripts, client-to-server events, replication,
    /// server-to-client events, client scripts.
    pub fn step(&mut self, dt: f64) -> StepReport {
        self.server.step(dt);

        let incoming: Vec<(u64, Vec<Wire>)> =
            self.bus.client_to_server.borrow_mut().drain(..).collect();
        for (remote, args) in incoming {
            let handlers = self.bus.server_handler(remote);
            let mut values = Vec::new();
            if let Some(player) = self.player_ud() {
                values.push(player);
            }
            for arg in &args {
                if let Ok(v) = from_wire(&self.server.lua, arg) {
                    values.push(v);
                }
            }
            self.server.fire(&handlers, values);
        }

        self.replicate();

        let outgoing: Vec<(u64, Vec<Wire>)> =
            self.bus.server_to_client.borrow_mut().drain(..).collect();
        for (remote, args) in outgoing {
            let handlers = self.bus.client_handler(remote);
            let mut values = Vec::new();
            for arg in &args {
                if let Ok(v) = from_wire(&self.client.lua, arg) {
                    values.push(v);
                }
            }
            self.client.fire(&handlers, values);
        }

        self.client.step(dt);

        let logs = self.drain_logs();
        StepReport {
            logs,
            tree: self.client_doc.borrow().tree_json(),
        }
    }

    /// Take everything the two sides have logged since the last call.
    pub fn drain_logs(&self) -> Vec<String> {
        let mut logs: Vec<String> = self
            .server
            .log
            .borrow_mut()
            .drain(..)
            .map(|l| format!("{}{l}", Side::Server.tag()))
            .collect();
        logs.extend(
            self.client
                .log
                .borrow_mut()
                .drain(..)
                .map(|l| format!("{}{l}", Side::Client.tag())),
        );
        logs
    }

    /// Server-side tree, for the editor after a play session ends.
    pub fn server_document(&self) -> Document {
        self.server_doc.borrow().clone()
    }

    pub fn server_tree(&self) -> String {
        self.server_doc.borrow().tree_json()
    }

    pub fn client_tree(&self) -> String {
        self.client_doc.borrow().tree_json()
    }
}

/// Run one snippet as a server `Script` in a fresh world, the way the Studio
/// "run on server" action does: the snippet gets the authoritative document and
/// the server API surface, and nothing the editor has open is touched.
pub fn run_snippet_on_server(source: &str) -> LuaResult<(Vec<String>, String)> {
    let mut doc = Document::new();
    let samples: Vec<u64> = doc
        .instances
        .values()
        .filter(|i| i.class == "Script")
        .map(|i| i.id)
        .collect();
    for id in samples {
        doc.delete_direct(id);
    }
    if let Some(sss) = doc.service("ServerScriptService") {
        let id = doc.create_internal("Script", Some(sss));
        if let Some(inst) = doc.instances.get_mut(&id) {
            inst.name = "Snippet".into();
            inst.source = source.to_string();
        }
    }
    let mut play = Play::start(doc)?;
    let mut logs = play.drain_logs();
    // One simulated second, so a snippet with task.wait has time to continue.
    for _ in 0..30 {
        logs.extend(play.step(1.0 / 30.0).logs);
    }
    logs.extend(play.drain_logs());
    Ok((logs, play.server_tree()))
}

#[cfg(test)]
mod tests {
    use super::*;
    use serde_json::json;

    fn doc_with(scripts: &[(&str, &str, &str)]) -> Document {
        // (parent class, class, source)
        let mut doc = Document::new();
        for (parent_class, class, source) in scripts {
            let parent = doc.service(parent_class).unwrap();
            let id = doc.create_internal(class, Some(parent));
            if let Some(inst) = doc.instances.get_mut(&id) {
                inst.name = format!("{class}1");
                inst.source = source.to_string();
            }
        }
        doc
    }

    fn part(doc: &mut Document) -> u64 {
        let ws = doc.service("Workspace").unwrap();
        let id = doc.create_internal("Part", Some(ws));
        if let Some(inst) = doc.instances.get_mut(&id) {
            inst.name = "Part".into();
        }
        id
    }

    fn all_logs(play: &mut Play, ticks: usize, dt: f64) -> Vec<String> {
        let mut out = Vec::new();
        for _ in 0..ticks {
            out.extend(play.step(dt).logs);
        }
        out
    }

    #[test]
    fn server_script_runs_and_prints_on_the_server() {
        let doc = doc_with(&[("ServerScriptService", "Script", "print('server up', 6 * 7)")]);
        let mut play = Play::start(doc).unwrap();
        let logs = all_logs(&mut play, 1, 1.0 / 60.0);
        assert!(
            logs.iter().any(|l| l.contains("[server] server up\t42")),
            "{logs:?}"
        );
        assert!(
            play.server_scripts.contains(&"Script1".to_string()),
            "{:?}",
            play.server_scripts
        );
        assert!(play.client_scripts.is_empty());
    }

    #[test]
    fn local_script_never_runs_on_the_server() {
        let doc = doc_with(&[(
            "ServerScriptService",
            "LocalScript",
            "print('should not run on server')",
        )]);
        let mut play = Play::start(doc).unwrap();
        let logs = all_logs(&mut play, 2, 1.0 / 60.0);
        assert!(
            !play.server_scripts.contains(&"LocalScript1".to_string()),
            "{:?}",
            play.server_scripts
        );
        assert!(
            logs.iter().all(|l| !l.contains("should not run")),
            "{logs:?}"
        );
    }

    #[test]
    fn server_changes_replicate_to_the_client() {
        let mut doc = doc_with(&[(
            "ServerScriptService",
            "Script",
            "workspace.Part.Name = 'RenamedByServer'",
        )]);
        part(&mut doc);
        let mut play = Play::start(doc).unwrap();
        let tree = play.step(1.0 / 60.0).tree;
        assert!(tree.contains("RenamedByServer"), "{tree}");
    }

    #[test]
    fn client_write_does_not_reach_the_server() {
        let mut doc = Document::new();
        part(&mut doc);
        let starter = doc.service("StarterGui").unwrap();
        let id = doc.create_internal("LocalScript", Some(starter));
        {
            let inst = doc.instances.get_mut(&id).unwrap();
            inst.name = "Client".into();
            // The client may change its own copy; the server keeps its value and
            // the next replication puts the server value back.
            inst.source = r#"
local part = workspace:FindFirstChild('Part')
part.Name = 'HackedByClient'
print('client sees', part.Name)
"#
            .into();
        }
        let mut play = Play::start(doc).unwrap();
        let logs = all_logs(&mut play, 3, 1.0 / 60.0);
        assert!(logs.iter().all(|l| !l.contains("[error]")), "{logs:?}");
        assert!(
            logs.iter()
                .any(|l| l.contains("[client] client sees\tHackedByClient")),
            "{logs:?}"
        );
        let server_tree = play.server_tree();
        assert!(!server_tree.contains("HackedByClient"), "{server_tree}");
        let client_tree = play.client_tree();
        assert!(!client_tree.contains("HackedByClient"), "{client_tree}");
    }

    #[test]
    fn task_wait_resumes_across_ticks() {
        let doc = doc_with(&[(
            "ServerScriptService",
            "Script",
            r#"
local count = 0
for i = 1, 3 do
    count = count + 1
    print('tick', count)
    task.wait(0.1)
end
print('done', count)
"#,
        )]);
        let mut play = Play::start(doc).unwrap();
        let logs = all_logs(&mut play, 1, 0.016);
        assert!(logs.iter().any(|l| l.contains("tick\t1")), "{logs:?}");
        assert!(!logs.iter().any(|l| l.contains("tick\t2")), "{logs:?}");
        let logs = all_logs(&mut play, 10, 0.016);
        assert!(logs.iter().any(|l| l.contains("tick\t2")), "{logs:?}");
        let logs = all_logs(&mut play, 20, 0.016);
        assert!(logs.iter().any(|l| l.contains("done\t3")), "{logs:?}");
    }

    #[test]
    fn remote_event_round_trip() {
        let mut doc = doc_with(&[(
            "ServerScriptService",
            "Script",
            r#"
local remote = game:GetService('ReplicatedStorage'):FindFirstChild('Remote')
remote.OnServerEvent:Connect(function(player, n)
    remote:FireAllClients(n * 2)
end)
"#,
        )]);
        let starter = doc.service("StarterGui").unwrap();
        let id = doc.create_internal("LocalScript", Some(starter));
        doc.instances.get_mut(&id).unwrap().name = "Client".into();
        doc.instances.get_mut(&id).unwrap().source = r#"
local remote = game:GetService('ReplicatedStorage'):FindFirstChild('Remote')
remote.OnClientEvent:Connect(function(n) print('got', n) end)
remote:FireServer(21)
"#
        .into();
        let rs = doc.service("ReplicatedStorage").unwrap();
        let remote = doc.create_internal("RemoteEvent", Some(rs));
        doc.instances.get_mut(&remote).unwrap().name = "Remote".into();

        let mut play = Play::start(doc).unwrap();
        let logs = all_logs(&mut play, 3, 1.0 / 60.0);
        assert!(
            logs.iter().any(|l| l.contains("[client] got\t42")),
            "{logs:?}"
        );
    }

    #[test]
    fn endless_loop_is_stopped_by_the_budget() {
        let doc = doc_with(&[("ServerScriptService", "Script", "while true do end")]);
        let mut play = Play::start(doc).unwrap();
        let start = std::time::Instant::now();
        let logs = all_logs(&mut play, 2, 1.0 / 60.0);
        assert!(start.elapsed().as_secs() < 10);
        assert!(
            logs.iter().any(|l| l.contains("budget")),
            "endless loop must be reported: {logs:?}"
        );
    }

    #[test]
    fn module_script_require_returns_a_table() {
        let mut doc = doc_with(&[(
            "ServerScriptService",
            "Script",
            "local m = require(script.Parent.Module)\nprint('answer', m.answer)",
        )]);
        let sss = doc.service("ServerScriptService").unwrap();
        let module = doc.create_internal("ModuleScript", Some(sss));
        doc.instances.get_mut(&module).unwrap().name = "Module".into();
        doc.instances.get_mut(&module).unwrap().source = "return { answer = 42 }".into();
        let mut play = Play::start(doc).unwrap();
        let logs = all_logs(&mut play, 1, 1.0 / 60.0);
        assert!(
            logs.iter().any(|l| l.contains("[server] answer\t42")),
            "{logs:?}"
        );
    }

    #[test]
    fn starter_gui_local_script_lands_in_player_gui() {
        let mut doc = doc_with(&[("StarterGui", "LocalScript", "print('from player gui')")]);
        doc.instances
            .values_mut()
            .find(|i| i.class == "LocalScript")
            .unwrap()
            .name = "Hud".to_string();
        let mut play = Play::start(doc).unwrap();
        let tree = play.step(1.0 / 60.0).tree;
        assert!(tree.contains("PlayerGui"), "{tree}");
        assert!(tree.contains("Hud"), "{tree}");
        assert_eq!(play.client_scripts, vec!["Hud".to_string()]);
    }

    #[test]
    fn heartbeat_fires_every_tick() {
        let doc = doc_with(&[(
            "ServerScriptService",
            "Script",
            r#"
local n = 0
RunService.Heartbeat:Connect(function(dt) n = n + 1 print('beat', n) end)
"#,
        )]);
        let mut play = Play::start(doc).unwrap();
        let logs = all_logs(&mut play, 3, 1.0 / 60.0);
        let beats: Vec<&String> = logs.iter().filter(|l| l.contains("beat")).collect();
        assert!(beats.len() >= 2, "{logs:?}");
    }

    #[test]
    fn snippet_runs_as_a_server_script() {
        let (logs, _tree) = run_snippet_on_server("print('hello server')").unwrap();
        assert!(
            logs.iter().any(|l| l.contains("[server] hello server")),
            "{logs:?}"
        );
    }

    #[test]
    fn snippet_keeps_running_across_the_second() {
        let (logs, _) = run_snippet_on_server(
            "local n = 0\nwhile n < 3 do n = n + 1 task.wait(0.2) print('n', n) end",
        )
        .unwrap();
        assert!(logs.iter().any(|l| l.contains("n\t3")), "{logs:?}");
    }

    #[test]
    fn snippet_can_build_in_the_world_it_runs_in() {
        let (logs, tree) = run_snippet_on_server(
            "local p = Instance.new('Part')\np.Name = 'FromSnippet'\np.Parent = workspace",
        )
        .unwrap();
        assert!(logs.iter().all(|l| !l.contains("[error]")), "{logs:?}");
        assert!(tree.contains("FromSnippet"), "{tree}");
    }

    #[test]
    fn server_storage_never_reaches_the_client() {
        let mut doc = doc_with(&[]);
        let storage = doc.create_internal("ServerStorage", Some(doc.root));
        doc.instances.get_mut(&storage).unwrap().name = "ServerStorage".into();
        let secret = doc.create_internal("Part", Some(storage));
        doc.instances.get_mut(&secret).unwrap().name = "Secret".into();
        let play = Play::start(doc).unwrap();
        assert!(!play.client_tree().contains("Secret"));
        let _ = json!(null);
    }
}
