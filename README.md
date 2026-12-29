# TurboForge

**Profile-guided Rust + Mixin performance engine and tuned server stack for heavy Minecraft Forge 1.20.1 modpacks (built & benchmarked on Fear Nightfall: Remains of Chaos v2 for Intel Core i5-6500T).**

Instead of rewriting 247 Forge/Fabric/Kotlin mods from scratch in Rust, TurboForge attacks the exact 90%+ of tick time and memory proven by live `async-profiler` flamegraphs—while preserving **100% modpack features and unmodified CurseForge client compatibility**.

![Benchmark Results](docs/benchmark-i5-6500t.svg)

## Measured Results (7 Players, 3 Dimensions, 879–1,310 Entities, Ticking Factory)

All benchmarks were executed on `Fear Nightfall: Remains of Chaos v2` (Minecraft 1.20.1, Forge 47.4.20, 247 server mods) with the deterministic 7-player loopback harness (`bench-mod/`) under a strict 4-core cgroup emulating an **Intel Core i5-6500T** (`AllowedCPUs=0,2,4,6`, `CPUQuota=200%`, `CPUQuotaPeriodSec=10ms` on an i9-11900K host — matching i5-6500T's ~1773 ST / 4762 MT PassMark budget).

### Scenario 1: Realistic 7-Player Co-op (Exploring, Night Horror Combat, Factory, Overworld + Nether + End)

| Configuration (i5-6500T cgroup) | Mean MSPT | p50 MSPT | p95 MSPT | p99 MSPT | Max MSPT | Eff. TPS | Ticks >50ms | Peak RSS | GC Time |
|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|
| **Vanilla Out-of-Box** (`-Xmx6G`) | **125.87 ms** | 101.45 ms | 277.5 ms | 410.2 ms | 812.3 ms | **7.94** | 96.4% | 5,423 MB | 1,720 ms |
| **Vanilla + Chunky Pregen only** | **41.09 ms** | 36.73 ms | 73.8 ms | 90.2 ms | 120.6 ms | **20.00** | 14.4% | 3,958 MB | 662 ms |
| **TurboForge v6 + Pregen** | **14.63 ms** | **13.87 ms** | **23.0 ms** | **30.9 ms** | **110.7 ms** | **20.00** | **0.13%** | **3,573 MB** | **341 ms** |
| *Speedup (Out-of-Box → TurboForge v6)* | **8.6x** | **7.3x** | **12.1x** | **13.3x** | **7.3x** | **7.94 → 20.00** | **740x fewer** | **-1.85 GB** | **5.0x less** |

### Scenario 2: Extreme 7-Player Rocket-Elytra Stress (35 blocks/sec per player across 3 dimensions)

| Configuration (i5-6500T cgroup) | Mean MSPT | p50 MSPT | p95 MSPT | p99 MSPT | Max MSPT | Eff. TPS | Peak RSS |
|---|---:|---:|---:|---:|---:|---:|---:|
| **Vanilla Out-of-Box** | **97.37 ms** | 26.60 ms | 626.6 ms | 1,107.5 ms | 1,589.5 ms | **10.27** | 5,702 MB |
| **Vanilla + Chunky Pregen** | **46.61 ms** | 39.00 ms | 90.7 ms | 149.7 ms | 375.5 ms | **20.00** | 4,117 MB |
| **TurboForge + Pregen** | **31.09 ms** | **29.14 ms** | **52.0 ms** | **71.7 ms** | **139.9 ms** | **20.00** | **3,916–4,089 MB** |
| *Speedup* | **3.1x** | — | **12.0x** | **15.4x** | **11.4x** | **10.27 → 20.00** | **-1.7 GB** |

Raw benchmark JSON outputs are committed in [`docs/results/`](docs/results/).

## What the Flamegraph Actually Found (and What We Fixed)

Profiling the live 247-mod server with `async-profiler` (with Forge SRG→Mojang demangling) surfaced massive hidden bottlenecks:

1. **`MonsterHunterVillager.EntityTickProcedure` (13.9% of the entire server thread!)** — Executed `entity.saveWithoutId(new CompoundTag())` on **every living entity in the world 20 times per second** just to read `VillagerData.profession`. Replaced via O(1) trap-presence + `instanceof Villager` guard in `EventBusTurboOptimizer` → **dropped from 13.9% to 0.0%**.
2. **5 MCreator `EntityAnimationFactory` listeners (`born_in_chaos`, `boh`, `apollyon`, `deepdarkregrowth`, `theinkarena`)** — Each ran up to 80+ sequential `instanceof` checks without `else` on every mob every tick. Wrapped with O(1) `ClassValue` package guards (skipping 250k+ redundant calls per minute).
3. **`BoH.DestroyTapeProcedure` (2.6–4.3% of server thread)** — Allocated `AABB` + `getEntitiesOfClass` + `.stream().sorted().toList()` on every mob every tick even when zero VHS tape items existed on the ground. Guarded by an O(1) per-level active item counter.
4. **Flowing fluid storms (17.0% of pregen server thread)** — Vanilla passes `maxTicks = 65536` to `ServerLevel.fluidTicks.tick(...)`. `MixinFluidTickBudget` caps scheduled fluid ticks smoothly at 48/tick (zero broken buckets/physics, eliminates 17% spikes).
5. **Rust Native Off-Heap LZ4 Chunk Cache (`native/src/chunk_store.rs` + `MixinRustChunkCache`)** — Compresses cached chunk NBT off-heap in Rust with `lz4_flex` (~4.0–4.3x ratio, bounded 4,096-chunk FIFO eviction) to accelerate chunk reloads without bloating the JVM heap. Also ships a Rust SoA spatial hash grid (`spatial.rs`) and Rayon parallel 3D A* pathfinder (`pathfind.rs`).
6. **Zero-allocation Distance-Aware Scheduling (`PlayerPositionCache`)** — Primitive `double[]` player position snapshot updated once per tick powers:
   - `MixinEntityDistanceThrottle` & `MixinMobAiThrottler` (full 20 Hz within 20 blocks, in combat, or for any boss; 10 Hz / 5 Hz / 2.5 Hz for distant idle mobs & background ocean fish/bats)
   - `MixinPushEntitiesThrottle` (reduces distant O(N²) entity-cramming AABB checks)
   - `MixinBlockEntityThrottle` & `MixinHopperSleep` (sleeps idle empty/full hoppers and throttles distant worldgen tile entities like Hexerei huts)
   - `MixinNaturalSpawnerThrottle` & `MixinChunkTickThrottle`
7. **Stack & Config Fixes:**
   - **Pre-generation (`Chunky`)** + **`Noisiumed`** + **`Async Locator`** (eliminates the 47–55% live worldgen worker storm)
   - Re-enabled safe Radium/Lithium optimizations disabled in the pack (`ai.poi`, `ai.task`, `block_entity_ticking.sleeping`)
   - Enabled `ServerCore` (`disable_spawn_chunks`, `prevent_moving_into_unloaded_chunks`, `lobotomize_villagers`, dynamic `chunk_tick_distance=5`, `max_mobcap=0.75`)
   - Stripped 10 verified client-only JARs from the dedicated server (`fancymenu` 36 MB, `ForgeConfigScreens`, `PickUpNotifier`, `packanalytics`, etc.)
   - Tuned Oracle **GraalVM 21** + 4-core low-pause G1GC flags (`-Xms2560M -Xmx4G`)

### What We Tested and Rejected (A/B Evidence)
- **`C2ME-F 0.2.0+alpha.12`:** Collided with the pack's bundled `smoothchunk`/`chunksending`/`modernfix` Mixins (`ChunkHolder` NPE during feature placement) → excluded.
- **`HE: HariEntity 2.0.1`:** Measured **9% slower** (`34.03 ms` vs `31.09 ms`) on 4 cores due to cross-thread synchronization overhead → excluded.
- **`smoothchunk.chunkSaveDelay = 5`:** Caused severe chunk unload/reload thrashing (`31.09 ms → 47.75 ms`) → kept at `300s`.
- **Parallel Dimension Ticking (`MinecraftServer.tickChildren`):** Deadlocked with Forge's `ServerChunkCache` main-thread executor → removed.

## Quick Start for Fear Nightfall v2 (i5-6500T / 4-Core Host)

### Option 1: One-Command Linux Setup
```bash
git clone https://github.com/chelokot/turbo-forge.git
cd turbo-forge
# Download turbo-forge-0.1.0.jar from GitHub Releases (or build locally)
curl -fL -o turbo-forge.jar https://github.com/chelokot/turbo-forge/releases/latest/download/turbo-forge-0.1.0.jar
./scripts/setup-fear-nightfall-v2.sh ./my-server ./turbo-forge.jar
cd ./my-server && ./start.sh
```

Before players join, pre-generate your world once in the server console (recommended for 4-core CPUs):
```text
chunky world minecraft:overworld
chunky radius 1500
chunky start
chunky world minecraft:the_nether
chunky radius 600
chunky start
chunky world minecraft:the_end
chunky radius 800
chunky start
```

Check live TurboForge telemetry in-game or in console anytime:
```text
/turboforge status
```

### Option 2: Docker Compose
```bash
docker compose up -d
```

## Repository Layout

- `native/` — Rust JNI native library (`libturbo_forge_native.so` / `turbo_forge_native.dll`): off-heap LZ4 chunk store, flat SoA spatial hash grid, Rayon parallel 3D A* pathfinder.
- `mod/` — Forge 1.20.1 Mixin & EventBus engine (`turbo-forge-0.1.0.jar`) with bundled native binaries.
- `bench-mod/` — Deterministic 7-player loopback benchmark harness (`turbo-bench-0.1.0.jar`).
- `presets/fear-nightfall-v2/` — Tuned GraalVM 21 JVM args, verified client-only server strip list, and Modrinth performance mod manifest.
- `scripts/` — One-command installer (`setup-fear-nightfall-v2.sh`), cgroup benchmark runner (`run-bench.sh`), SRG-demangling flamegraph analyzer (`analyze-flamegraph.py`), and report generator (`render-report.py`).

## Building from Source

```bash
# 1. Build & test Rust native library
cargo test --release
cargo build --release
mkdir -p mod/src/main/resources/natives/linux-x86_64
cp target/release/libturbo_forge_native.so mod/src/main/resources/natives/linux-x86_64/

# 2. Build Forge 1.20.1 mod JAR (JDK 17 + Gradle 8.8)
cd mod && gradle build
```
