mod luau;
mod model;
mod runtime;

use jni::objects::{JClass, JString};
use jni::sys::{jboolean, jlong, jstring, JNI_FALSE, JNI_TRUE};
use jni::JNIEnv;
use model::Document;
use serde_json::Value;
use std::sync::Mutex;

pub struct StudioSession {
    doc: Mutex<Document>,
    play: Mutex<Option<runtime::Play>>,
}

fn js(env: &mut JNIEnv, s: String) -> jstring {
    env.new_string(s)
        .map(|s| s.into_raw())
        .unwrap_or(std::ptr::null_mut())
}

fn get(env: &mut JNIEnv, s: &JString) -> String {
    env.get_string(s).map(|s| s.into()).unwrap_or_default()
}

unsafe fn session<'a>(handle: jlong) -> Option<&'a StudioSession> {
    if handle == 0 {
        None
    } else {
        Some(&*(handle as *const StudioSession))
    }
}

fn lock<'a>(session: &'a StudioSession) -> std::sync::MutexGuard<'a, Document> {
    session.doc.lock().unwrap_or_else(|e| e.into_inner())
}

#[no_mangle]
pub extern "system" fn Java_com_ginger_client_studio_StudioNative_nativeNew(
    _env: JNIEnv,
    _class: JClass,
) -> jlong {
    Box::into_raw(Box::new(StudioSession {
        doc: Mutex::new(Document::new()),
        play: Mutex::new(None),
    })) as jlong
}

#[no_mangle]
pub extern "system" fn Java_com_ginger_client_studio_StudioNative_nativeFree(
    _env: JNIEnv,
    _class: JClass,
    handle: jlong,
) {
    if handle != 0 {
        unsafe {
            drop(Box::from_raw(handle as *mut StudioSession));
        }
    }
}

#[no_mangle]
pub extern "system" fn Java_com_ginger_client_studio_StudioNative_nativeTree(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
) -> jstring {
    let Some(s) = (unsafe { session(handle) }) else {
        return js(&mut env, "{}".into());
    };
    js(&mut env, lock(s).tree_json())
}

#[no_mangle]
pub extern "system" fn Java_com_ginger_client_studio_StudioNative_nativeGet(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
    id: jlong,
) -> jstring {
    let Some(s) = (unsafe { session(handle) }) else {
        return js(&mut env, "{}".into());
    };
    js(&mut env, lock(s).instance_json(id as u64))
}

#[no_mangle]
pub extern "system" fn Java_com_ginger_client_studio_StudioNative_nativeCreate(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
    class: JString,
    parent: jlong,
) -> jlong {
    let Some(s) = (unsafe { session(handle) }) else {
        return 0;
    };
    let class = get(&mut env, &class);
    let parent = if parent > 0 {
        Some(parent as u64)
    } else {
        None
    };
    lock(s).create(&class, parent) as jlong
}

#[no_mangle]
pub extern "system" fn Java_com_ginger_client_studio_StudioNative_nativeSet(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
    id: jlong,
    key: JString,
    value: JString,
) -> jboolean {
    let Some(s) = (unsafe { session(handle) }) else {
        return JNI_FALSE;
    };
    let key = get(&mut env, &key);
    let raw = get(&mut env, &value);
    let value: Value = serde_json::from_str(&raw).unwrap_or(Value::Null);
    if lock(s).set(id as u64, &key, &value) {
        JNI_TRUE
    } else {
        JNI_FALSE
    }
}

#[no_mangle]
pub extern "system" fn Java_com_ginger_client_studio_StudioNative_nativeRename(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
    id: jlong,
    name: JString,
) -> jboolean {
    let Some(s) = (unsafe { session(handle) }) else {
        return JNI_FALSE;
    };
    let name = get(&mut env, &name);
    if lock(s).rename(id as u64, &name) {
        JNI_TRUE
    } else {
        JNI_FALSE
    }
}

#[no_mangle]
pub extern "system" fn Java_com_ginger_client_studio_StudioNative_nativeDelete(
    _env: JNIEnv,
    _class: JClass,
    handle: jlong,
    id: jlong,
) -> jboolean {
    let Some(s) = (unsafe { session(handle) }) else {
        return JNI_FALSE;
    };
    if lock(s).delete(id as u64) {
        JNI_TRUE
    } else {
        JNI_FALSE
    }
}

#[no_mangle]
pub extern "system" fn Java_com_ginger_client_studio_StudioNative_nativeRun(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
    source: JString,
) -> jstring {
    let Some(s) = (unsafe { session(handle) }) else {
        return js(&mut env, "[error] studio unavailable".into());
    };
    let source = get(&mut env, &source);
    let out = {
        let mut doc = lock(s);
        luau::run(&mut doc, &source)
    };
    js(&mut env, out)
}

fn strings(values: Vec<String>) -> Value {
    Value::Array(values.into_iter().map(Value::String).collect())
}

/// Start play mode: server scripts run against the authoritative document, the
/// client runs against a replicated copy.
#[no_mangle]
pub extern "system" fn Java_com_ginger_client_studio_StudioNative_nativePlayStart(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
) -> jstring {
    let Some(s) = (unsafe { session(handle) }) else {
        return js(
            &mut env,
            r#"{"ok":false,"error":"studio unavailable"}"#.into(),
        );
    };
    let mut slot = s.play.lock().unwrap_or_else(|e| e.into_inner());
    if slot.is_some() {
        return js(&mut env, r#"{"ok":true,"playing":true}"#.into());
    }
    let doc = {
        let doc = lock(s);
        doc.clone()
    };
    match runtime::Play::start(doc) {
        Ok(play) => {
            let response = serde_json::json!({
                "ok": true,
                "playing": true,
                "serverScripts": strings(play.server_scripts.clone()),
                "clientScripts": strings(play.client_scripts.clone()),
                "logs": strings(play.drain_logs()),
                "tree": play.client_tree(),
            });
            *slot = Some(play);
            js(&mut env, response.to_string())
        }
        Err(e) => js(
            &mut env,
            serde_json::json!({"ok": false, "error": e.to_string()}).to_string(),
        ),
    }
}

/// Advance both sides by `dt_millis` and return what they logged.
#[no_mangle]
pub extern "system" fn Java_com_ginger_client_studio_StudioNative_nativePlayStep(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
    dt_millis: jlong,
    with_tree: jboolean,
) -> jstring {
    let Some(s) = (unsafe { session(handle) }) else {
        return js(&mut env, r#"{"playing":false}"#.into());
    };
    let mut slot = s.play.lock().unwrap_or_else(|e| e.into_inner());
    let Some(play) = slot.as_mut() else {
        return js(&mut env, r#"{"playing":false}"#.into());
    };
    let dt = (dt_millis.max(0) as f64 / 1000.0).min(0.25);
    let report = play.step(dt);
    let mut response = serde_json::json!({
        "playing": true,
        "logs": strings(report.logs),
    });
    if with_tree != JNI_FALSE {
        response["tree"] = Value::String(report.tree);
    }
    js(&mut env, response.to_string())
}

/// Stop play mode and keep the server's world, the way leaving play in Studio
/// does not throw away what a Script built.
#[no_mangle]
pub extern "system" fn Java_com_ginger_client_studio_StudioNative_nativePlayStop(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
) -> jstring {
    let Some(s) = (unsafe { session(handle) }) else {
        return js(&mut env, r#"{"playing":false}"#.into());
    };
    let mut slot = s.play.lock().unwrap_or_else(|e| e.into_inner());
    let Some(play) = slot.take() else {
        return js(&mut env, r#"{"playing":false}"#.into());
    };
    let logs = play.drain_logs();
    let server = play.server_document();
    let tree = play.server_tree();
    {
        let mut doc = lock(s);
        *doc = server;
    }
    js(
        &mut env,
        serde_json::json!({"playing": false, "logs": strings(logs), "tree": tree}).to_string(),
    )
}

#[no_mangle]
pub extern "system" fn Java_com_ginger_client_studio_StudioNative_nativePlayState(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
) -> jstring {
    let Some(s) = (unsafe { session(handle) }) else {
        return js(&mut env, r#"{"playing":false}"#.into());
    };
    let playing = s.play.lock().unwrap_or_else(|e| e.into_inner()).is_some();
    js(
        &mut env,
        serde_json::json!({"playing": playing}).to_string(),
    )
}

/// Run a snippet as a server `Script` in a fresh world and return what it logged.
#[no_mangle]
pub extern "system" fn Java_com_ginger_client_studio_StudioNative_nativeServerRun(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
    source: JString,
) -> jstring {
    if (unsafe { session(handle) }).is_none() {
        return js(
            &mut env,
            r#"{"ok":false,"error":"studio unavailable"}"#.into(),
        );
    }
    let source = get(&mut env, &source);
    match runtime::run_snippet_on_server(&source) {
        Ok((logs, tree)) => js(
            &mut env,
            serde_json::json!({"ok": true, "logs": strings(logs), "tree": tree}).to_string(),
        ),
        Err(e) => js(
            &mut env,
            serde_json::json!({"ok": false, "error": e.to_string()}).to_string(),
        ),
    }
}

#[no_mangle]
pub extern "system" fn Java_com_ginger_client_studio_StudioNative_nativeUndo(
    _env: JNIEnv,
    _class: JClass,
    handle: jlong,
) -> jboolean {
    let Some(s) = (unsafe { session(handle) }) else {
        return JNI_FALSE;
    };
    if lock(s).undo() {
        JNI_TRUE
    } else {
        JNI_FALSE
    }
}

#[no_mangle]
pub extern "system" fn Java_com_ginger_client_studio_StudioNative_nativeRedo(
    _env: JNIEnv,
    _class: JClass,
    handle: jlong,
) -> jboolean {
    let Some(s) = (unsafe { session(handle) }) else {
        return JNI_FALSE;
    };
    if lock(s).redo() {
        JNI_TRUE
    } else {
        JNI_FALSE
    }
}

#[no_mangle]
pub extern "system" fn Java_com_ginger_client_studio_StudioNative_nativeSave(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
) -> jstring {
    let Some(s) = (unsafe { session(handle) }) else {
        return js(&mut env, "{}".into());
    };
    js(&mut env, lock(s).save_pretty())
}

#[no_mangle]
pub extern "system" fn Java_com_ginger_client_studio_StudioNative_nativeLoad(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
    raw: JString,
) -> jboolean {
    let Some(s) = (unsafe { session(handle) }) else {
        return JNI_FALSE;
    };
    let raw = get(&mut env, &raw);
    if lock(s).load(&raw) {
        JNI_TRUE
    } else {
        JNI_FALSE
    }
}

#[no_mangle]
pub extern "system" fn Java_com_ginger_client_studio_StudioNative_nativeLog(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
) -> jstring {
    let Some(s) = (unsafe { session(handle) }) else {
        return js(&mut env, String::new());
    };
    js(&mut env, lock(s).log.join("\n"))
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn script_can_create_a_part() {
        let mut doc = Document::new();
        let out = luau::run(
            &mut doc,
            "print('hello studio')\nlocal p = Instance.new('Part')\np.Name = 'FromScript'\np.Position = Vector3.new(1, 5, 2)\np.Size = Vector3.new(2, 2, 2)\np.Color = Color3.fromRGB(255, 0, 0)\np.Parent = workspace\n",
        );
        assert!(out.contains("hello studio"), "{out}");
        assert!(doc.instances.values().any(|i| i.name == "FromScript"));
        let part = doc
            .instances
            .values()
            .find(|i| i.name == "FromScript")
            .unwrap();
        assert_eq!(part.class, "Part");
        assert_eq!(
            part.props.get("Position"),
            Some(&model::PropValue::Vector3([1.0, 5.0, 2.0]))
        );
    }

    #[test]
    fn script_errors_are_reported() {
        let mut doc = Document::new();
        let out = luau::run(&mut doc, "this is not luau");
        assert!(out.contains("[error]"), "{out}");
    }

    #[test]
    fn undo_redo_round_trip() {
        let mut doc = Document::new();
        let id = doc.create("Part", doc.service("Workspace"));
        assert!(doc.instances.contains_key(&id));
        assert!(doc.undo());
        assert!(!doc.instances.contains_key(&id));
        assert!(doc.redo());
        assert!(doc.instances.contains_key(&id));
    }

    #[test]
    fn save_and_load_round_trip() {
        let mut doc = Document::new();
        let id = doc.create("Part", doc.service("Workspace"));
        doc.rename(id, "SavedPart");
        let raw = doc.save_pretty();
        let mut other = Document::new();
        assert!(other.load(&raw));
        assert!(other.instances.values().any(|i| i.name == "SavedPart"));
    }

    #[test]
    fn tree_json_is_nested() {
        let doc = Document::new();
        let tree = doc.tree_json();
        assert!(tree.contains("Workspace"));
        assert!(tree.contains("Baseplate"));
        assert!(tree.contains("children"));
    }
}
