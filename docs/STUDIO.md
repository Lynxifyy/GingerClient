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
- `task.wait`, `task.spawn`, `task.delay`, `task.defer`, `task.cancel` (real
  scheduler in play mode, see below)

Not supported yet: `TweenService`, physics, meshes, terrain, and multi-user
collaboration.

## Play: server and client

`Script` runs on the **server**, `LocalScript` runs on the **client**, and the
client only ever sees a replica. That split is what makes a project behave in
Ginger Studio the way it behaves in Roblox, so it is a first-class mode rather
than a single global VM.

| Side | Runs | Sees |
|---|---|---|
| server | every `Script` outside `StarterGui` | the authoritative document, including `ServerScriptService` and `ServerStorage` |
| client | every `LocalScript` (including `StarterGui`'s, copied into `PlayerGui`) | the replicated document: no server `Script`s, no server-only services, no server script source |

`src/runtime.rs` owns this:

- **Replication** runs after every server tick: instances created, renamed,
  reparented or deleted on the server are mirrored on the client, and the next
  replication puts the server's value back over any client-side edit. A client
  write never reaches the server document.
- **`RemoteEvent`** is the way across. `remote:FireServer(...)` is delivered to
  `remote.OnServerEvent:Connect(function(player, ...) end)` on the next server
  tick, and `FireAllClients` / `FireClient` go back to `OnClientEvent`. Only
  numbers, strings, booleans, nil and plain tables cross, like Roblox.
- **`RunService.Heartbeat`** and **`Stepped`** fire on both sides each tick, and
  `game:GetService("RunService")` returns them.
- **Scheduler**: `task.wait(t)` yields the running script and resumes it when the
  clock passes `t`, so a `while true do task.wait(1) ... end` loop behaves like a
  server loop instead of freezing the editor.
- **Budget**: each side gets a fixed number of VM interrupts per tick. A script
  that spins (`while true do end`) is stopped and reported as
  `[error] ... exceeded its per-tick budget`; it cannot lock up a phone.
- **Errors** are per script: one failing `Script` is reported and dropped, the
  rest keep running.
- **`require`** loads a `ModuleScript` once per side and caches the result, the
  same way `require` does in Roblox.

Two entry points:

- **Run on server** (`nativeServerRun`) puts the snippet in a fresh world as a
  `Script` under `ServerScriptService`, runs a simulated second, and returns the
  `[server]` log lines. The open project is untouched.
- **Play** (`nativePlayStart` / `nativePlayStep` / `nativePlayStop`) starts the
  whole session from the open document, ticks it at the frame rate, and streams
  `[server]` and `[client]` lines. Stopping keeps the server's world, so what a
  `Script` built is still there afterwards.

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
- server scripts run, `LocalScript`s do not run on the server
- server changes replicate to the client, client writes do not reach the server
- `task.wait` resumes across ticks, `Heartbeat` fires every tick
- `RemoteEvent` round trip client → server → client
- an endless loop is stopped by the per-tick budget
- `require` of a `ModuleScript` returns its value
- `StarterGui` local scripts land in `PlayerGui`
- `ServerStorage` never reaches the client
- the "run on server" snippet path, including one that keeps running

## UI

The Studio tab has two halves, **Document** (the place) and **Scripts** (the Luau
workspace):

- **Document** is the Studio: tree, 3D view, inspector, script editor and Play.
- **Scripts** is the module workspace: your modules, Scratch, Output and the API.

- **Explorer**: services and instances, expandable, class icons and colours.
- **Inspector**: name, class, parent, typed properties, vector and colour editors,
  add child, delete.
- **Script**: line numbers, Luau highlighting, Run, Save to the instance.
- **Viewport**: projected grid and boxes, drag to orbit, pinch to zoom, tap to
  select, double-tap to reset.
- **Output**: script log and a Luau command bar.
- **API**: the supported surface, in the app.
