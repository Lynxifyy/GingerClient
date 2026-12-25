use crate::model::{Document, PropValue};
use crate::runtime::{to_wire, Bus, Side};
use mlua::{AnyUserData, Function, Lua, MetaMethod, UserData, UserDataMethods, Value, Variadic};
use std::cell::RefCell;
use std::rc::Rc;

#[derive(Clone)]
pub(crate) struct InstanceRef {
    pub id: u64,
    pub doc: Rc<RefCell<Document>>,
    pub side: Side,
    pub bus: Option<Rc<Bus>>,
}

pub(crate) fn make_with(
    lua: &Lua,
    id: u64,
    doc: &Rc<RefCell<Document>>,
    side: Side,
    bus: Option<Rc<Bus>>,
) -> mlua::Result<AnyUserData> {
    lua.create_userdata(InstanceRef {
        id,
        doc: doc.clone(),
        side,
        bus,
    })
}

/// A Roblox-style signal: `Connect` returns a connection whose `Disconnect`
/// clears the slot, so a handler can be removed while others keep firing.
pub(crate) struct SignalRef {
    pub handlers: Rc<RefCell<Vec<Option<Function>>>>,
}

pub(crate) struct ConnectionRef {
    pub handlers: Rc<RefCell<Vec<Option<Function>>>>,
    pub index: usize,
}

impl UserData for SignalRef {
    fn add_methods<M: UserDataMethods<Self>>(methods: &mut M) {
        methods.add_method("Connect", |lua, this, f: Function| {
            let mut handlers = this.handlers.borrow_mut();
            let index = handlers.len();
            handlers.push(Some(f));
            drop(handlers);
            lua.create_userdata(ConnectionRef {
                handlers: this.handlers.clone(),
                index,
            })
        });
    }
}

impl UserData for ConnectionRef {
    fn add_methods<M: UserDataMethods<Self>>(methods: &mut M) {
        methods.add_method("Disconnect", |_, this, _: ()| {
            if let Some(slot) = this.handlers.borrow_mut().get_mut(this.index) {
                *slot = None;
            }
            Ok(())
        });
    }
}

fn vector_table(lua: &Lua, v: &[f64; 3]) -> mlua::Result<Value> {
    let t = lua.create_table()?;
    t.set("x", v[0])?;
    t.set("y", v[1])?;
    t.set("z", v[2])?;
    Ok(Value::Table(t))
}

fn color_table(lua: &Lua, v: &[f64; 4]) -> mlua::Result<Value> {
    let t = lua.create_table()?;
    t.set("r", v[0])?;
    t.set("g", v[1])?;
    t.set("b", v[2])?;
    t.set("a", v[3])?;
    Ok(Value::Table(t))
}

fn prop_value(lua: &Lua, value: &PropValue) -> mlua::Result<Value> {
    Ok(match value {
        PropValue::Bool(v) => Value::Boolean(*v),
        PropValue::Number(v) => Value::Number(*v),
        PropValue::Text(v) => Value::String(lua.create_string(v)?),
        PropValue::Vector3(v) => vector_table(lua, v)?,
        PropValue::Color(v) => color_table(lua, v)?,
    })
}

fn from_lua(value: &Value) -> Option<PropValue> {
    match value {
        Value::Boolean(v) => Some(PropValue::Bool(*v)),
        Value::Integer(v) => Some(PropValue::Number(*v as f64)),
        Value::Number(v) => Some(PropValue::Number(*v)),
        Value::String(v) => Some(PropValue::Text(
            v.to_str().map(|s| s.to_string()).unwrap_or_default(),
        )),
        Value::Table(t) => {
            let x = t.get::<Option<f64>>("x").ok().flatten();
            let y = t.get::<Option<f64>>("y").ok().flatten();
            let z = t.get::<Option<f64>>("z").ok().flatten();
            if let (Some(x), Some(y), Some(z)) = (x, y, z) {
                return Some(PropValue::Vector3([x, y, z]));
            }
            let r = t.get::<Option<f64>>("r").ok().flatten();
            let g = t.get::<Option<f64>>("g").ok().flatten();
            let b = t.get::<Option<f64>>("b").ok().flatten();
            if let (Some(r), Some(g), Some(b)) = (r, g, b) {
                return Some(PropValue::Color([
                    r,
                    g,
                    b,
                    t.get::<Option<f64>>("a").ok().flatten().unwrap_or(1.0),
                ]));
            }
            None
        }
        _ => None,
    }
}

pub(crate) fn display(value: &Value) -> String {
    match value {
        Value::Nil => "nil".into(),
        Value::Boolean(v) => v.to_string(),
        Value::Integer(v) => v.to_string(),
        Value::Number(v) => {
            if v.fract() == 0.0 {
                format!("{}", *v as i64)
            } else {
                format!("{}", v)
            }
        }
        Value::String(v) => v.to_str().map(|s| s.to_string()).unwrap_or_default(),
        Value::Table(t) => {
            let x = t.get::<Option<f64>>("x").ok().flatten();
            let y = t.get::<Option<f64>>("y").ok().flatten();
            let z = t.get::<Option<f64>>("z").ok().flatten();
            if let (Some(x), Some(y), Some(z)) = (x, y, z) {
                format!("{x}, {y}, {z}")
            } else {
                let r = t.get::<Option<f64>>("r").ok().flatten();
                let g = t.get::<Option<f64>>("g").ok().flatten();
                let b = t.get::<Option<f64>>("b").ok().flatten();
                if let (Some(r), Some(g), Some(b)) = (r, g, b) {
                    format!("{r}, {g}, {b}")
                } else {
                    "table".into()
                }
            }
        }
        Value::UserData(u) => u
            .borrow::<InstanceRef>()
            .map(|r| {
                r.doc
                    .borrow()
                    .instances
                    .get(&r.id)
                    .map(|i| i.name.clone())
                    .unwrap_or_default()
            })
            .unwrap_or_default(),
        _ => "value".into(),
    }
}

impl UserData for InstanceRef {
    fn add_methods<M: UserDataMethods<Self>>(methods: &mut M) {
        methods.add_method("FindFirstChild", |lua, this, name: String| {
            let doc = this.doc.borrow();
            let found = doc.children(this.id).into_iter().find(|id| {
                doc.instances
                    .get(id)
                    .map(|i| i.name == name)
                    .unwrap_or(false)
            });
            match found {
                Some(id) => Ok(Value::UserData(make_with(
                    lua,
                    id,
                    &this.doc,
                    this.side,
                    this.bus.clone(),
                )?)),
                None => Ok(Value::Nil),
            }
        });
        methods.add_method("WaitForChild", |lua, this, name: String| {
            let doc = this.doc.borrow();
            let found = doc.children(this.id).into_iter().find(|id| {
                doc.instances
                    .get(id)
                    .map(|i| i.name == name)
                    .unwrap_or(false)
            });
            match found {
                Some(id) => Ok(Value::UserData(make_with(
                    lua,
                    id,
                    &this.doc,
                    this.side,
                    this.bus.clone(),
                )?)),
                None => Ok(Value::Nil),
            }
        });
        methods.add_method("GetChildren", |lua, this, _: ()| {
            let ids = this.doc.borrow().children(this.id);
            let mut out = Vec::with_capacity(ids.len());
            for id in ids {
                out.push(Value::UserData(make_with(
                    lua,
                    id,
                    &this.doc,
                    this.side,
                    this.bus.clone(),
                )?));
            }
            Ok(out)
        });
        methods.add_method("GetDescendants", |lua, this, _: ()| {
            fn walk(
                lua: &Lua,
                doc: &Rc<RefCell<Document>>,
                side: Side,
                bus: Option<Rc<Bus>>,
                id: u64,
                out: &mut Vec<Value>,
            ) -> mlua::Result<()> {
                let kids = doc.borrow().children(id);
                for kid in kids {
                    out.push(Value::UserData(make_with(
                        lua,
                        kid,
                        doc,
                        side,
                        bus.clone(),
                    )?));
                    walk(lua, doc, side, bus.clone(), kid, out)?;
                }
                Ok(())
            }
            let mut out = Vec::new();
            walk(
                lua,
                &this.doc,
                this.side,
                this.bus.clone(),
                this.id,
                &mut out,
            )?;
            Ok(out)
        });
        methods.add_method("Destroy", |_, this, _: ()| {
            let mut doc = this.doc.borrow_mut();
            if this.side == Side::Editor {
                doc.delete(this.id);
            } else {
                doc.delete_direct(this.id);
            }
            Ok(())
        });
        // RemoteEvent: a LocalScript calls FireServer, the server handles it and
        // answers with FireAllClients / FireClient.
        methods.add_method("FireServer", |_, this, args: Variadic<Value>| {
            if this.side == Side::Client {
                if let Some(bus) = &this.bus {
                    bus.client_to_server
                        .borrow_mut()
                        .push((this.id, args.iter().map(to_wire).collect()));
                }
            }
            Ok(())
        });
        methods.add_method("FireAllClients", |_, this, args: Variadic<Value>| {
            if this.side == Side::Server {
                if let Some(bus) = &this.bus {
                    bus.server_to_client
                        .borrow_mut()
                        .push((this.id, args.iter().map(to_wire).collect()));
                }
            }
            Ok(())
        });
        methods.add_method(
            "FireClient",
            |_, this, (_player, args): (Value, Variadic<Value>)| {
                if this.side == Side::Server {
                    if let Some(bus) = &this.bus {
                        bus.server_to_client
                            .borrow_mut()
                            .push((this.id, args.iter().map(to_wire).collect()));
                    }
                }
                Ok(())
            },
        );
        methods.add_method("Clone", |lua, this, _: ()| {
            let parent = this
                .doc
                .borrow()
                .instances
                .get(&this.id)
                .and_then(|i| i.parent);
            let id = this.doc.borrow_mut().clone_subtree(this.id, parent);
            match id {
                Some(id) => Ok(Value::UserData(make_with(
                    lua,
                    id,
                    &this.doc,
                    this.side,
                    this.bus.clone(),
                )?)),
                None => Ok(Value::Nil),
            }
        });
        methods.add_method("IsA", |_, this, class: String| {
            let doc = this.doc.borrow();
            let Some(inst) = doc.instances.get(&this.id) else {
                return Ok(false);
            };
            let base = matches!(class.as_str(), "BasePart" | "PVInstance")
                && matches!(inst.class.as_str(), "Part" | "SpawnLocation" | "WedgePart");
            Ok(inst.class == class || base)
        });
        methods.add_method("GetFullName", |_, this, _: ()| {
            let doc = this.doc.borrow();
            let mut names = Vec::new();
            let mut current = Some(this.id);
            while let Some(id) = current {
                if let Some(inst) = doc.instances.get(&id) {
                    names.push(inst.name.clone());
                    current = inst.parent;
                } else {
                    break;
                }
            }
            names.reverse();
            Ok(names.join("."))
        });
        methods.add_meta_method(MetaMethod::ToString, |_, this, _: ()| {
            let doc = this.doc.borrow();
            Ok(doc
                .instances
                .get(&this.id)
                .map(|i| i.name.clone())
                .unwrap_or_default())
        });
        methods.add_meta_method(MetaMethod::Index, |lua, this, key: String| {
            let doc = this.doc.borrow();
            let Some(inst) = doc.instances.get(&this.id) else {
                return Ok(Value::Nil);
            };
            match key.as_str() {
                "Name" => Ok(Value::String(lua.create_string(&inst.name)?)),
                "ClassName" => Ok(Value::String(lua.create_string(&inst.class)?)),
                "Parent" => match inst.parent {
                    Some(id) => Ok(Value::UserData(make_with(
                        lua,
                        id,
                        &this.doc,
                        this.side,
                        this.bus.clone(),
                    )?)),
                    None => Ok(Value::Nil),
                },
                "Source" => Ok(Value::String(lua.create_string(&inst.source)?)),
                "OnServerEvent" | "OnClientEvent" => {
                    let Some(bus) = &this.bus else {
                        return Ok(Value::Nil);
                    };
                    let server = key == "OnServerEvent";
                    if server != (this.side == Side::Server) {
                        return Ok(Value::Nil);
                    }
                    let slot = if server {
                        bus.server_handler(this.id)
                    } else {
                        bus.client_handler(this.id)
                    };
                    Ok(Value::UserData(
                        lua.create_userdata(SignalRef { handlers: slot })?,
                    ))
                }
                _ => {
                    if let Some(value) = inst.props.get(&key) {
                        return prop_value(lua, value);
                    }
                    let child = doc.children(this.id).into_iter().find(|id| {
                        doc.instances
                            .get(id)
                            .map(|i| i.name == key)
                            .unwrap_or(false)
                    });
                    match child {
                        Some(id) => Ok(Value::UserData(make_with(
                            lua,
                            id,
                            &this.doc,
                            this.side,
                            this.bus.clone(),
                        )?)),
                        None => Ok(Value::Nil),
                    }
                }
            }
        });
        methods.add_meta_method_mut(
            MetaMethod::NewIndex,
            |_, this, (key, value): (String, Value)| {
                match key.as_str() {
                    "Parent" => {
                        let parent = match &value {
                            Value::UserData(u) => Some(u.borrow::<InstanceRef>()?.id),
                            Value::Nil => None,
                            _ => return Ok(()),
                        };
                        write_prop(
                            &mut this.doc.borrow_mut(),
                            this.side,
                            this.id,
                            "Parent",
                            &serde_json::json!(parent),
                        );
                    }
                    "Name" | "Source" => {
                        if let Some(text) = value.as_str() {
                            write_prop(
                                &mut this.doc.borrow_mut(),
                                this.side,
                                this.id,
                                &key,
                                &serde_json::json!(text.to_string()),
                            );
                        }
                    }
                    _ => {
                        if let Some(prop) = from_lua(&value) {
                            write_prop(
                                &mut this.doc.borrow_mut(),
                                this.side,
                                this.id,
                                &key,
                                &prop.to_json(),
                            );
                        }
                    }
                }
                Ok(())
            },
        );
    }
}

fn write_prop(
    doc: &mut Document,
    side: Side,
    id: u64,
    key: &str,
    value: &serde_json::Value,
) -> bool {
    if side == Side::Editor {
        doc.set(id, key, value)
    } else {
        doc.apply_direct(id, key, value)
    }
}

pub(crate) fn install_base(
    lua: &Lua,
    doc: &Rc<RefCell<Document>>,
    log: &Rc<RefCell<Vec<String>>>,
    side: Side,
    bus: Option<Rc<Bus>>,
) -> mlua::Result<()> {
    let g = lua.globals();
    let log_print = log.clone();
    g.set(
        "print",
        lua.create_function(move |_, args: Variadic<Value>| {
            log_print
                .borrow_mut()
                .push(args.iter().map(display).collect::<Vec<_>>().join("\t"));
            Ok(())
        })?,
    )?;
    let log_warn = log.clone();
    g.set(
        "warn",
        lua.create_function(move |_, args: Variadic<Value>| {
            log_warn.borrow_mut().push(format!(
                "[warn] {}",
                args.iter().map(display).collect::<Vec<_>>().join("\t")
            ));
            Ok(())
        })?,
    )?;
    let log_error = log.clone();
    g.set(
        "error",
        lua.create_function(move |_, args: Variadic<Value>| {
            log_error.borrow_mut().push(format!(
                "[error] {}",
                args.iter().map(display).collect::<Vec<_>>().join("\t")
            ));
            Ok(())
        })?,
    )?;

    let task = lua.create_table()?;
    task.set("wait", lua.create_function(|_, _: Option<f64>| Ok(0.0))?)?;
    task.set(
        "spawn",
        lua.create_function(|_, f: mlua::Function| {
            f.call::<()>(())?;
            Ok(())
        })?,
    )?;
    task.set(
        "defer",
        lua.create_function(|_, f: mlua::Function| {
            f.call::<()>(())?;
            Ok(())
        })?,
    )?;
    task.set(
        "delay",
        lua.create_function(|_, (_t, f): (f64, mlua::Function)| {
            f.call::<()>(())?;
            Ok(())
        })?,
    )?;
    g.set("task", task)?;
    g.set("wait", lua.create_function(|_, _: Option<f64>| Ok(0.0))?)?;

    let v3 = lua.create_table()?;
    v3.set(
        "new",
        lua.create_function(|lua, (x, y, z): (f64, f64, f64)| vector_table(lua, &[x, y, z]))?,
    )?;
    g.set("Vector3", v3)?;
    let c3 = lua.create_table()?;
    c3.set(
        "new",
        lua.create_function(|lua, (r, g, b): (f64, f64, f64)| color_table(lua, &[r, g, b, 1.0]))?,
    )?;
    c3.set(
        "fromRGB",
        lua.create_function(|lua, (r, g, b): (f64, f64, f64)| {
            color_table(lua, &[r / 255.0, g / 255.0, b / 255.0, 1.0])
        })?,
    )?;
    g.set("Color3", c3)?;

    let instance = lua.create_table()?;
    let new_doc = doc.clone();
    let new_bus = bus.clone();
    instance.set(
        "new",
        lua.create_function(move |lua, class: String| {
            let id = new_doc.borrow_mut().create(&class, None);
            Ok(Value::UserData(make_with(
                lua,
                id,
                &new_doc,
                side,
                new_bus.clone(),
            )?))
        })?,
    )?;
    g.set("Instance", instance)?;

    let game = lua.create_table()?;
    game.set("Name", "Game")?;
    game.set("ClassName", "DataModel")?;
    let service_doc = doc.clone();
    let service_bus = bus.clone();
    game.set(
        "GetService",
        lua.create_function(move |lua, (_this, name): (Value, String)| {
            let doc = service_doc.borrow();
            let id = doc.service(&name).or_else(|| {
                doc.instances
                    .values()
                    .find(|i| i.name == name)
                    .map(|i| i.id)
            });
            match id {
                Some(id) => Ok(Value::UserData(make_with(
                    lua,
                    id,
                    &service_doc,
                    side,
                    service_bus.clone(),
                )?)),
                None => Ok(Value::Nil),
            }
        })?,
    )?;
    for name in [
        "Workspace",
        "Players",
        "Lighting",
        "ReplicatedStorage",
        "ServerScriptService",
        "StarterGui",
        "SoundService",
        "Terrain",
    ] {
        let id = { doc.borrow().service(name) };
        if let Some(id) = id {
            game.set(
                name,
                Value::UserData(make_with(lua, id, doc, side, bus.clone())?),
            )?;
        }
    }
    g.set("game", game)?;
    if let Some(workspace) = doc.borrow().service("Workspace") {
        g.set(
            "workspace",
            Value::UserData(make_with(lua, workspace, doc, side, bus.clone())?),
        )?;
    }
    Ok(())
}

fn setup(
    lua: &Lua,
    doc: &Rc<RefCell<Document>>,
    log: &Rc<RefCell<Vec<String>>>,
    source: &str,
) -> mlua::Result<()> {
    install_base(lua, doc, log, Side::Editor, None)?;
    let g = lua.globals();
    let sss = { doc.borrow().service("ServerScriptService") };
    let existing = {
        let doc_ref = doc.borrow();
        doc_ref
            .instances
            .values()
            .find(|i| i.class == "Script" && i.name == "Command")
            .map(|i| i.id)
    };
    let command = existing
        .or_else(|| sss.map(|parent| doc.borrow_mut().create_internal("Script", Some(parent))));
    if let Some(id) = command {
        if let Some(inst) = doc.borrow_mut().instances.get_mut(&id) {
            inst.name = "Command".into();
            inst.source = source.to_string();
        }
        g.set(
            "script",
            Value::UserData(make_with(lua, id, doc, Side::Editor, None)?),
        )?;
    }
    Ok(())
}

pub fn run(doc: &mut Document, source: &str) -> String {
    let cell = Rc::new(RefCell::new(doc.clone()));
    let log = Rc::new(RefCell::new(Vec::new()));
    let lua = Lua::new();
    if let Err(e) = setup(&lua, &cell, &log, source) {
        log.borrow_mut().push(format!("[error] {e}"));
    }
    if let Err(e) = lua.load(source).set_name("Studio").exec() {
        log.borrow_mut().push(format!("[error] {e}"));
    }
    let mut updated = cell.borrow().clone();
    updated.log = log.borrow().clone();
    *doc = updated;
    doc.log.join("\n")
}
