use serde::{Deserialize, Serialize};
use serde_json::{json, Map, Value};
use std::collections::BTreeMap;

#[derive(Clone, Debug, PartialEq, Serialize, Deserialize)]
#[serde(tag = "type", content = "value")]
pub enum PropValue {
    Bool(bool),
    Number(f64),
    Text(String),
    Vector3([f64; 3]),
    Color([f64; 4]),
}

impl PropValue {
    pub fn to_json(&self) -> Value {
        match self {
            PropValue::Bool(v) => json!(v),
            PropValue::Number(v) => json!(v),
            PropValue::Text(v) => json!(v),
            PropValue::Vector3(v) => json!({"x": v[0], "y": v[1], "z": v[2]}),
            PropValue::Color(v) => json!({"r": v[0], "g": v[1], "b": v[2], "a": v[3]}),
        }
    }

    pub fn from_json(value: &Value) -> Option<Self> {
        match value {
            Value::Bool(v) => Some(PropValue::Bool(*v)),
            Value::Number(v) => v.as_f64().map(PropValue::Number),
            Value::String(v) => Some(PropValue::Text(v.clone())),
            Value::Object(o) => {
                if let (Some(x), Some(y), Some(z)) = (o.get("x"), o.get("y"), o.get("z")) {
                    return Some(PropValue::Vector3([x.as_f64()?, y.as_f64()?, z.as_f64()?]));
                }
                if let (Some(r), Some(g), Some(b)) = (o.get("r"), o.get("g"), o.get("b")) {
                    return Some(PropValue::Color([
                        r.as_f64()?,
                        g.as_f64()?,
                        b.as_f64()?,
                        o.get("a").and_then(Value::as_f64).unwrap_or(1.0),
                    ]));
                }
                None
            }
            _ => None,
        }
    }
}

#[derive(Clone, Debug, Serialize, Deserialize)]
pub struct Instance {
    pub id: u64,
    pub class: String,
    pub name: String,
    pub parent: Option<u64>,
    #[serde(default)]
    pub props: BTreeMap<String, PropValue>,
    #[serde(default)]
    pub source: String,
}

#[derive(Clone, Debug, Serialize, Deserialize)]
pub struct Document {
    pub instances: BTreeMap<u64, Instance>,
    pub root: u64,
    pub next_id: u64,
    #[serde(skip)]
    pub history: Vec<String>,
    #[serde(skip)]
    pub future: Vec<String>,
    #[serde(skip)]
    pub log: Vec<String>,
}

impl Default for Document {
    fn default() -> Self {
        Self::new()
    }
}

impl Document {
    pub fn new() -> Self {
        let mut doc = Document {
            instances: BTreeMap::new(),
            root: 1,
            next_id: 2,
            history: Vec::new(),
            future: Vec::new(),
            log: Vec::new(),
        };
        doc.push_instance(1, "DataModel", "Game", None);
        for (class, name) in [
            ("Workspace", "Workspace"),
            ("Players", "Players"),
            ("Lighting", "Lighting"),
            ("ReplicatedStorage", "ReplicatedStorage"),
            ("ServerScriptService", "ServerScriptService"),
            ("StarterGui", "StarterGui"),
            ("SoundService", "SoundService"),
            ("Terrain", "Terrain"),
        ] {
            let id = doc.next_id;
            doc.push_instance(id, class, name, Some(1));
        }
        let workspace = doc.service("Workspace").unwrap_or(2);
        let baseplate = doc.create_internal("Part", Some(workspace));
        if let Some(part) = doc.instances.get_mut(&baseplate) {
            part.name = "Baseplate".into();
            part.props
                .insert("Position".into(), PropValue::Vector3([0.0, -0.5, 0.0]));
            part.props
                .insert("Size".into(), PropValue::Vector3([64.0, 1.0, 64.0]));
            part.props
                .insert("Color".into(), PropValue::Color([0.32, 0.34, 0.38, 1.0]));
            part.props.insert("Anchored".into(), PropValue::Bool(true));
            part.props
                .insert("CanCollide".into(), PropValue::Bool(true));
            part.props
                .insert("Transparency".into(), PropValue::Number(0.0));
            part.props
                .insert("Shape".into(), PropValue::Text("Block".into()));
        }
        let spawn = doc.create_internal("SpawnLocation", Some(workspace));
        if let Some(part) = doc.instances.get_mut(&spawn) {
            part.name = "SpawnLocation".into();
            part.props
                .insert("Position".into(), PropValue::Vector3([0.0, 0.5, 0.0]));
            part.props
                .insert("Size".into(), PropValue::Vector3([6.0, 1.0, 6.0]));
            part.props
                .insert("Color".into(), PropValue::Color([0.22, 0.55, 0.95, 1.0]));
            part.props.insert("Anchored".into(), PropValue::Bool(true));
        }
        let scripts = doc.service("ServerScriptService").unwrap_or(6);
        let script = doc.create_internal("Script", Some(scripts));
        if let Some(s) = doc.instances.get_mut(&script) {
            s.name = "Hello".into();
            s.source = "print(\"Hello from Ginger Studio\")\nlocal part = Instance.new(\"Part\")\npart.Name = \"Spawned\"\npart.Position = Vector3.new(0, 4, 0)\npart.Size = Vector3.new(3, 1, 3)\npart.Color = Color3.fromRGB(232, 128, 58)\npart.Parent = workspace\n".into();
        }
        doc.log.push("[studio] document created".into());
        doc
    }

    fn push_instance(&mut self, id: u64, class: &str, name: &str, parent: Option<u64>) -> u64 {
        self.instances.insert(
            id,
            Instance {
                id,
                class: class.into(),
                name: name.into(),
                parent,
                props: BTreeMap::new(),
                source: String::new(),
            },
        );
        if id >= self.next_id {
            self.next_id = id + 1;
        }
        id
    }

    fn default_props(class: &str) -> BTreeMap<String, PropValue> {
        let mut p = BTreeMap::new();
        match class {
            "Part" | "SpawnLocation" => {
                p.insert("Position".into(), PropValue::Vector3([0.0, 2.0, 0.0]));
                p.insert("Size".into(), PropValue::Vector3([4.0, 1.0, 2.0]));
                p.insert("Color".into(), PropValue::Color([0.85, 0.45, 0.22, 1.0]));
                p.insert("Anchored".into(), PropValue::Bool(class == "SpawnLocation"));
                p.insert("CanCollide".into(), PropValue::Bool(true));
                p.insert("Transparency".into(), PropValue::Number(0.0));
                p.insert("Reflectance".into(), PropValue::Number(0.0));
                p.insert("Shape".into(), PropValue::Text("Block".into()));
                p.insert("Material".into(), PropValue::Text("Plastic".into()));
            }
            "Script" | "LocalScript" | "ModuleScript" => {
                p.insert("Enabled".into(), PropValue::Bool(true));
            }
            "PointLight" | "SpotLight" | "SurfaceLight" => {
                p.insert("Brightness".into(), PropValue::Number(1.0));
                p.insert("Range".into(), PropValue::Number(16.0));
                p.insert("Color".into(), PropValue::Color([1.0, 1.0, 1.0, 1.0]));
                p.insert("Enabled".into(), PropValue::Bool(true));
            }
            "Sound" => {
                p.insert("Volume".into(), PropValue::Number(0.5));
                p.insert("Looped".into(), PropValue::Bool(false));
                p.insert("SoundId".into(), PropValue::Text(String::new()));
            }
            "TextLabel" | "TextButton" => {
                p.insert("Text".into(), PropValue::Text("Label".into()));
                p.insert("TextColor".into(), PropValue::Color([1.0, 1.0, 1.0, 1.0]));
                p.insert("BackgroundTransparency".into(), PropValue::Number(0.0));
            }
            "Frame" => {
                p.insert("Size".into(), PropValue::Vector3([200.0, 100.0, 0.0]));
                p.insert(
                    "BackgroundColor".into(),
                    PropValue::Color([0.12, 0.12, 0.14, 1.0]),
                );
                p.insert("BackgroundTransparency".into(), PropValue::Number(0.0));
            }
            "Camera" => {
                p.insert("FieldOfView".into(), PropValue::Number(70.0));
            }
            _ => {}
        }
        p
    }

    pub fn service(&self, class: &str) -> Option<u64> {
        self.instances
            .values()
            .find(|i| i.class == class)
            .map(|i| i.id)
    }

    pub fn children(&self, id: u64) -> Vec<u64> {
        let mut out: Vec<u64> = self
            .instances
            .values()
            .filter(|i| i.parent == Some(id))
            .map(|i| i.id)
            .collect();
        out.sort_unstable();
        out
    }

    pub fn create_internal(&mut self, class: &str, parent: Option<u64>) -> u64 {
        let id = self.next_id;
        self.next_id += 1;
        let name = class.to_string();
        let parent = parent
            .filter(|p| self.instances.contains_key(p))
            .or(Some(self.root));
        self.instances.insert(
            id,
            Instance {
                id,
                class: class.into(),
                name,
                parent,
                props: Self::default_props(class),
                source: String::new(),
            },
        );
        id
    }

    pub fn create(&mut self, class: &str, parent: Option<u64>) -> u64 {
        self.snapshot();
        self.create_internal(class, parent)
    }

    /// Write without touching undo history. The play runtime replicates and
    /// applies script writes through this, so a loop that sets a property every
    /// frame does not serialise the whole document each time.
    pub fn apply_direct(&mut self, id: u64, key: &str, value: &Value) -> bool {
        self.apply(id, key, value)
    }

    /// Delete without touching undo history.
    pub fn delete_direct(&mut self, id: u64) -> bool {
        if id == self.root || !self.instances.contains_key(&id) {
            return false;
        }
        let mut stack = vec![id];
        while let Some(current) = stack.pop() {
            let kids = self.children(current);
            stack.extend(kids);
            self.instances.remove(&current);
        }
        true
    }

    pub fn set(&mut self, id: u64, key: &str, value: &Value) -> bool {
        self.snapshot();
        if !self.apply(id, key, value) {
            self.history.pop();
            return false;
        }
        true
    }

    fn apply(&mut self, id: u64, key: &str, value: &Value) -> bool {
        if key == "Parent" {
            let parent = value.as_u64();
            if parent.is_some() && !self.instances.contains_key(&parent.unwrap()) {
                return false;
            }
            if parent == Some(id) {
                return false;
            }
            if parent.is_some() || value.is_null() {
                if let Some(inst) = self.instances.get_mut(&id) {
                    inst.parent = parent;
                    return true;
                }
            }
            return false;
        }
        let Some(inst) = self.instances.get_mut(&id) else {
            return false;
        };
        match key {
            "Name" => {
                if let Some(v) = value.as_str() {
                    if !v.trim().is_empty() {
                        inst.name = v.trim().chars().take(64).collect();
                        return true;
                    }
                }
                false
            }
            "Source" => {
                if let Some(v) = value.as_str() {
                    inst.source = v.to_string();
                    true
                } else {
                    false
                }
            }
            _ => {
                if let Some(v) = PropValue::from_json(value) {
                    inst.props.insert(key.to_string(), v);
                    true
                } else {
                    false
                }
            }
        }
    }

    pub fn clone_subtree(&mut self, id: u64, parent: Option<u64>) -> Option<u64> {
        let src = self.instances.get(&id)?.clone();
        let new_id = self.next_id;
        self.next_id += 1;
        self.instances.insert(
            new_id,
            Instance {
                id: new_id,
                class: src.class,
                name: format!("{} copy", src.name),
                parent,
                props: src.props,
                source: src.source,
            },
        );
        for child in self.children(id) {
            self.clone_subtree(child, Some(new_id));
        }
        Some(new_id)
    }

    pub fn rename(&mut self, id: u64, name: &str) -> bool {
        self.set(id, "Name", &json!(name))
    }

    pub fn delete(&mut self, id: u64) -> bool {
        if id == self.root || !self.instances.contains_key(&id) {
            return false;
        }
        self.snapshot();
        let mut stack = vec![id];
        while let Some(current) = stack.pop() {
            let kids = self.children(current);
            stack.extend(kids);
            self.instances.remove(&current);
        }
        true
    }

    pub fn snapshot(&mut self) {
        let snap = self.to_json_string();
        self.history.push(snap);
        if self.history.len() > 100 {
            self.history.remove(0);
        }
        self.future.clear();
    }

    pub fn undo(&mut self) -> bool {
        let Some(prev) = self.history.pop() else {
            return false;
        };
        let current = self.to_json_string();
        self.future.push(current);
        self.restore(&prev)
    }

    pub fn redo(&mut self) -> bool {
        let Some(next) = self.future.pop() else {
            return false;
        };
        let current = self.to_json_string();
        self.history.push(current);
        self.restore(&next)
    }

    fn restore(&mut self, raw: &str) -> bool {
        let Ok(mut next) = serde_json::from_str::<Document>(raw) else {
            return false;
        };
        next.history = std::mem::take(&mut self.history);
        next.future = std::mem::take(&mut self.future);
        next.log = std::mem::take(&mut self.log);
        *self = next;
        true
    }

    pub fn to_json_string(&self) -> String {
        serde_json::to_string(self).unwrap_or_else(|_| "{}".into())
    }

    pub fn save_pretty(&self) -> String {
        serde_json::to_string_pretty(self).unwrap_or_else(|_| "{}".into())
    }

    pub fn load(&mut self, raw: &str) -> bool {
        let Ok(next) = serde_json::from_str::<Document>(raw) else {
            return false;
        };
        if !next.instances.contains_key(&next.root) {
            return false;
        }
        let mut next = next;
        next.history = std::mem::take(&mut self.history);
        next.future = std::mem::take(&mut self.future);
        next.log = std::mem::take(&mut self.log);
        *self = next;
        true
    }

    pub fn tree_json(&self) -> String {
        fn node(doc: &Document, id: u64) -> Value {
            let Some(inst) = doc.instances.get(&id) else {
                return Value::Null;
            };
            let children: Vec<Value> = doc.children(id).into_iter().map(|c| node(doc, c)).collect();
            let props: Map<String, Value> = inst
                .props
                .iter()
                .map(|(k, v)| (k.clone(), v.to_json()))
                .collect();
            json!({
                "id": id,
                "class": inst.class,
                "name": inst.name,
                "props": Value::Object(props),
                "children": children,
            })
        }
        node(self, self.root).to_string()
    }

    pub fn instance_json(&self, id: u64) -> String {
        let Some(inst) = self.instances.get(&id) else {
            return "{}".into();
        };
        let props: Map<String, Value> = inst
            .props
            .iter()
            .map(|(k, v)| (k.clone(), v.to_json()))
            .collect();
        json!({
            "id": inst.id,
            "class": inst.class,
            "icon": Self::class_icon(&inst.class),
            "name": inst.name,
            "parent": inst.parent,
            "props": Value::Object(props),
            "source": inst.source,
        })
        .to_string()
    }

    pub fn class_icon(class: &str) -> &'static str {
        match class {
            "Workspace" | "Terrain" => "terrain",
            "Lighting" => "light",
            "Players" => "account",
            "ReplicatedStorage" | "Folder" => "folder",
            "ServerScriptService" | "Script" | "LocalScript" | "ModuleScript" => "script",
            "StarterGui" | "ScreenGui" | "Frame" | "TextLabel" | "TextButton" => "layout",
            "SoundService" | "Sound" => "sound",
            "Part" | "SpawnLocation" | "WedgePart" => "part",
            "Model" => "model",
            "PointLight" | "SpotLight" | "SurfaceLight" => "light",
            _ => "cube",
        }
    }
}
