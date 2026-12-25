# In-game Luau executor

GingerClient ships two Luau runtimes:

* the **studio runtime** — the Luau VM embedded in the Rust preloader through
  `mlua`'s `luau` feature, reached by `Engine::run_script` → `ginger_queue_run_script`
  (metatables, backtick interpolation, `continue`, compound assignment, coroutines,
  `string.split`, `table.freeze` all work: verified against the shipped
  `libginger_preloader.a`); the vendored `native/third_party/luau` in this tree is the
  compiler used by the bridge;
* the **in-game runtime** — a bridge into the Luau core that already lives inside the
  Roblox client Ginger launched (`native/ginger_core/src/luau/bridge.cpp`).

The second one is what this document is about. It never loads a second VM: it locates
the VM *already running in the guest process*, hooks its chunk loader and pushes chunks
through the same `lua_State` the game uses, so scripts see the game's globals, its
`require`d modules and its event loop.

The module editor exposes it as **Run in game** (queue a chunk) and **Find the game VM**
(scan + attach, result in the `In-game VM:` line).

## Pipeline

```
libroblox.so on disk                  running process
┌──────────────────────┐   sigscan   ┌────────────────────────────┐
│ ELF sections          │────────────▶│ vaddr + load bias          │
│ .eh_frame_hdr → FDEs  │             │ hook::install(luau_load)   │
│ .rodata  → strings    │             │ trampoline + 12-byte jump  │
│ .text    → xrefs      │             └────────────┬───────────────┘
└──────────────────────┘                          │ game thread calls luau_load
                                                  ▼
                                   queue ─▶ compile ─▶ orig_load ─▶ lua_pcall
                                                                      │
                                                          restore L->top
```

### 1. Signature scan (`src/inject/sigscan.cpp`)

`sig::Image` maps the file, parses the section table and builds a function index from
`.eh_frame_hdr` (binary search table, pointer encodings `0x03`, `0x0b`, `0x1b`, `0x3a`,
`0x3b`). Every candidate address is validated as the start of an FDE, which is what makes
the call-graph walk possible without `.symtab`:

* `find_string(s)` → `.rodata` offset of a NUL-terminated literal;
* `string_refs(str)` → every `lea reg, [rip+disp]` whose target is `str`;
* `callers(fn)` / `callees(fn)` → direct `call rel32` sites, normalised to function starts
  through the FDE table.

`luau::scan()` then resolves what the bridge needs. If the image still exports
`luau_load` and `lua_pcall` in `.dynsym` (our fixture, a debuggable build) those values are
used directly, mangled names included. Retail Roblox exports neither, so the scan falls
back to structure alone:

| anchor | how it is found |
| --- | --- |
| `luau_load` | the only function that formats the bytecode header errors (`"%s: bytecode version mismatch (expected [%d..%d], got %d)"`, `"%s: bytecode types version mismatch..."`) |
| `luaD_pcall` | a callee of `luau_load` (the undump resolves `require()` through it) that contains a **register-indirect call** — `call r64`, the body pointer it was handed — which is what separates it from the allocator and the panic hook, both of which call through a struct field |
| `lua_pcall` | the small wrapper (≤0x120 bytes, ≤2 callees) around `luaD_pcall`. The pair is accepted only when exactly one candidate satisfies the whole chain; ambiguity fails closed and is reported, because a wrong address here would be called with `lua_pcall`'s signature and take the game down |
| `luaG_runerror` | the most-called small callee of the `"attempt to call missing method '%s' of %s"` formatter |

The tests resolve the fixture twice, once with symbols and once with structure only. When
the structural chain is decided it must give the same addresses as the symbol path, and a
chunk is then run through those offsets; when the compiler reshapes the two functions so
the chain is ambiguous, the test reports that instead of asserting a guess.

### 2. Hook (`src/inject/hook.cpp`, `src/inject/trampoline.cpp`)

`hook::install` writes a 12-byte absolute jump (`movabs rax, target; jmp rax`) over the
prologue, after relocating the displaced instructions into a trampoline. The x86-64
relocator decodes prefixes (legacy + REX), ModRM/SIB/displacement, `movabs`, `endbr64`,
rip-relative operands and `call/jmp rel32`; anything it does not understand is refused
instead of being copied, so a bad prologue can never corrupt the target.

### 3. Bridge (`src/luau/bridge.cpp`)

`Bridge::attach` verifies both anchors resolved, installs the hook and records the
runtime addresses. When the game loads a chunk:

1. the original `luau_load` runs first, so the host sees an untouched call;
2. the hook learns `lua_State`'s layout once (see below);
3. each queued chunk is compiled with the vendored compiler, loaded through the *host's*
   `luau_load` (so it shares the host's string table and bytecode version) and run with
   the host's `lua_pcall`;
4. `L->top` is restored afterwards, because `lua_pcall` leaves the closure popped (and an
   error object on the stack when it fails).

`lua_State` layout is not hard-coded: after `luau_load` returns, `top-1` holds the host's
own function value, so the bridge scans candidate `top` offsets (8, 16, 24, 32, 40, 48)
and TValue tag offsets (12, 8) for a value tagged `LUA_TFUNCTION` (7). Luau 0.663 with
`LUA_EXTRA_SIZE=1` comes out as `top=8`, `tag=12`, `TValue=16` bytes.

Only one drain runs at a time (mutex + re-entry flag), script errors become a status
string instead of propagating into the host, and chunks are dropped rather than executed
if the layout cannot be proven.

## What is verified

`ctest` builds `tests/fixture/luau_fixture.cpp`: a real Luau VM (same 0.663 sources, gcc
-O2, `-Wl,-s`, own thread, `lua_State` created and driven exactly like a game loader)
with only three exported symbols. Against it:

* `sigscan` resolves the string xref and the call edges of functions in the test binary;
* `luau::scan` returns offsets that match `dlsym` ground truth exactly for both
  `luau_load` and `lua_pcall` (and `luaD_pcall`, `luaG_runerror` internally);
* `Bridge::attach` succeeds, the hook fires on the fixture's first load, and a chunk
  queued from the test prints `ginger-in-vm 42` from inside the fixture's VM.

So the scanner, the relocator, the layout probe and the call path are all exercised on
real Luau machine code, not on mocks.

## Current limits

* **Anchor coverage depends on the build.** Roblox 2.748's x86_64 `libroblox.so`
  (118 MB, `x86_64` only in the extracted APK) still contains the bytecode-version error
  strings but nothing references them, so `scan` reports `load=no pcall=no` there and the
  bridge refuses to attach (only `luaG_runerror` and the method formatter resolve). That
  build needs either a version whose undump keeps those literals referenced, or a
  per-build offset table added to `Offsets` — attaching on a guess is never attempted.
* **arm64 is untested.** The relocator has an AArch64 path from the preloader work, but
  the extracted Roblox APK only ships `x86_64`, so the ARM path has no fixture yet.
* **ARMv7.** The 2.751.1587 bundle in `Roblox-Apks-for-research` V1 is
  armeabi-v7a only; `src/inject` has no Thumb-2 relocator or ARM decoder yet, and
  that build's undump strings are unreferenced too (see
  [ROBLOX-APK-2.751.1587.md](ROBLOX-APK-2.751.1587.md)).
* **Bytecode compatibility.** Chunks are compiled with the vendored 0.663 compiler. A
  client whose Luau is newer will reject them in `luau_load` (status:
  `undump rejected the chunk (bytecode version)`), which is the expected failure mode.
