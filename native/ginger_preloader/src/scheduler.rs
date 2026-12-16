//! Cooperative task scheduler built on Luau coroutines.
//!
//! Tasks are Luau threads. `task.wait(n)` yields `n` seconds; the scheduler
//! stores the due time and resumes when `now >= due`. The pop/resume/requeue
//! split exists so the scheduler never holds a borrow while Luau runs (a script
//! may call `task.spawn` from inside a resumed task).

use mlua::{Function, Lua, RegistryKey};

pub struct Task {
    pub key: RegistryKey,
    pub due: f64,
    pub tag: Option<String>,
    pub name: String,
    pub id: u64,
}

pub struct Scheduler {
    now: f64,
    tasks: Vec<Task>,
    next_id: u64,
}

impl Scheduler {
    pub fn new() -> Self {
        Self { now: 0.0, tasks: Vec::new(), next_id: 1 }
    }

    pub fn now(&self) -> f64 {
        self.now
    }

    pub fn advance(&mut self, dt: f64) {
        if dt.is_finite() && dt > 0.0 {
            self.now += dt;
        }
    }

    pub fn len(&self) -> usize {
        self.tasks.len()
    }

    pub fn is_empty(&self) -> bool {
        self.tasks.is_empty()
    }

    /// Create a Luau thread for `f` and schedule its first resume.
    pub fn spawn(
        &mut self,
        lua: &Lua,
        f: Function,
        delay: f64,
        tag: Option<String>,
        name: String,
    ) -> mlua::Result<u64> {
        let thread = lua.create_thread(f)?;
        let key = lua.create_registry_value(thread)?;
        let id = self.next_id;
        self.next_id += 1;
        self.tasks.push(Task { key, due: self.now + delay.max(0.0), tag, name, id });
        Ok(id)
    }

    /// Remove one task whose due time has passed. Returns `None` when none are due.
    pub fn pop_due(&mut self) -> Option<Task> {
        let now = self.now;
        let idx = self.tasks.iter().position(|t| t.due <= now)?;
        Some(self.tasks.swap_remove(idx))
    }

    pub fn requeue(&mut self, mut task: Task, wait_seconds: f64) {
        task.due = self.now + wait_seconds.max(0.0);
        self.tasks.push(task);
    }

    /// Remove and return every task belonging to a module tag.
    pub fn take_tag(&mut self, tag: &str) -> Vec<Task> {
        let mut taken = Vec::new();
        let mut keep = Vec::with_capacity(self.tasks.len());
        for t in std::mem::take(&mut self.tasks) {
            if t.tag.as_deref() == Some(tag) {
                taken.push(t);
            } else {
                keep.push(t);
            }
        }
        self.tasks = keep;
        taken
    }

    /// Remove every task (used on reload).
    pub fn take_all(&mut self) -> Vec<Task> {
        std::mem::take(&mut self.tasks)
    }

    pub fn has_tag(&self, tag: &str) -> bool {
        self.tasks.iter().any(|t| t.tag.as_deref() == Some(tag))
    }
}

impl Default for Scheduler {
    fn default() -> Self {
        Self::new()
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn spawn_schedules_at_delay() {
        let lua = Lua::new();
        let mut s = Scheduler::new();
        let f: Function = lua.load("return 1").into_function().unwrap();
        s.spawn(&lua, f, 0.5, None, "t".into()).unwrap();
        assert_eq!(s.len(), 1);
        assert!(s.pop_due().is_none(), "not due yet");
        s.advance(0.6);
        assert!(s.pop_due().is_some());
        assert!(s.is_empty());
    }

    #[test]
    fn tag_removal_is_scoped() {
        let lua = Lua::new();
        let mut s = Scheduler::new();
        let f: Function = lua.load("return 1").into_function().unwrap();
        s.spawn(&lua, f.clone(), 0.0, Some("a".into()), "a".into()).unwrap();
        s.spawn(&lua, f, 0.0, Some("b".into()), "b".into()).unwrap();
        let removed = s.take_tag("a");
        assert_eq!(removed.len(), 1);
        assert!(s.has_tag("b"));
        assert!(!s.has_tag("a"));
    }
}
