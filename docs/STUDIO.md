# Ginger Studio

Ginger Studio is an Android scene editor built on a Rust document core and a
Luau runtime. It is independent of Roblox's engine: it edits and runs its own
instance tree, so it works on a low-end device without a Roblox install.

## Layers

| Layer | File | Responsibility |
|---|---|---|
| Rust core | `native/studio_core/src/model.rs` | Instance tree, property types, defaults, undo/redo, JSON save/load |
| Rust Luau | `native/studio_core/src/luau.rs` | `game`, `workspace`, `Instance`, `Vector3`, `Color3`, `task`, `print` |
| JNI | `native/studio_core/src/lib.rs` | One handle per document; strings cross as JSON |
| Kotlin bridge | `studio/StudioNative.kt` | `System.loadLibrary("ginger_studio")` + externals |
| State | `studio/StudioState.kt` | Tree parsing, selection, background calls, local save |
| Viewport | `studio/StudioViewport.kt` | Projected 3D grid and boxes, orbit/pinch/tap |
| UI | `ui/screens/StudioScreen.kt` | Explorer, inspector, script editor, output, API |

## Document model

The root is a `DataModel` with the services `Workspace`, `Players`, `Lighting`,
`ReplicatedStorage`, `ServerScriptService`, `StarterGui`, `SoundService`, and
`Terrain`. A new document also contains a `Baseplate`, a `SpawnLocation`, and a
`Hello` script.

Property values are typed: `Bool`, `Number`, `Text`, `Vector3`, `Color`. Defaults
exist for parts, scripts, lights, sounds, text labels, frames, and cameras.

Every mutation pushes a snapshot. History is capped at 100 entries. `Undo` and
`Redo` restore a full document snapshot, so the tree, properties, and sources move
together.

## Luau surface

```lua
print("hello studio")
local part = Instance.new("Part")
part.Name = "Spawned"
part.Position = Vector3.new(0, 4, 0)
part.Size = Vector3.new(3, 1, 3)
part.Color = Color3.fromRGB(232, 128, 58)
part.Parent = workspace

local light = Instance.new("PointLight")
light.Parent = part
print(game:GetService("Workspace"):GetChildren())
```

Supported:

- `Instance.new(class)`
- `instance.Name`, `.ClassName`, `.Parent`, `.Source`
- `.Position`, `.Size`, `.Color`, and the other typed properties
- `:FindFirstChild`, `:WaitForChild`, `:GetChildren`, `:GetDescendants`
- `:Destroy`, `:Clone`, `:IsA`, `:GetFullName`
- `game:GetService(name)`, `workspace`, `script`
- `Vector3.new`, `Color3.new`, `Color3.fromRGB`
- `print`, `warn`, `error`
- `task.wait`, `task.spawn`, `task.delay`, `task.defer` (editor stubs; they run
  immediately)

Not supported yet: signals/events, `TweenService`, physics, meshes, terrain,
coroutines that yield across frames, and multi-user collaboration.

## Build and test

```bash
# host tests: Rust core + C++ engine
bash scripts/test-all.sh

# Android libraries + APK
bash scripts/build-rust.sh
./gradlew :app:assembleDebug
```

The Rust tests cover:

- a script that creates a part and sets typed properties
- a syntax error reported as `[error]`
- undo/redo of a created part
- save/load round trip
- nested tree JSON

## UI

- **Explorer**: services and instances, expandable, class icons and colours.
- **Inspector**: name, class, parent, typed properties, vector and colour editors,
  add child, delete.
- **Script**: line numbers, Luau highlighting, Run, Save to the instance.
- **Viewport**: projected grid and boxes, drag to orbit, pinch to zoom, tap to
  select, double-tap to reset.
- **Output**: script log and a Luau command bar.
- **API**: the supported surface, in the app.
