#!/usr/bin/env bash
set -euo pipefail

# One-command installer for Fear Nightfall: Remains of Chaos v2 + TurboForge
# Optimized for 4-core / 16 GB RAM hosts (e.g. Intel Core i5-6500T).
#
# Usage:
#   ./scripts/setup-fear-nightfall-v2.sh [target_dir] [turbo_forge_jar_path]

TARGET_DIR="${1:-./fear-nightfall-v2-turbo}"
TURBO_JAR="${2:-}"
ROOT_DIR="$(cd "$(dirname "$0")/.." && pwd)"
PRESET_DIR="$ROOT_DIR/presets/fear-nightfall-v2"

mkdir -p "$TARGET_DIR"
TARGET_DIR="$(cd "$TARGET_DIR" && pwd)"

echo "=== [1/6] Downloading Fear Nightfall: Remains of Chaos v2 Server Pack ==="
if [ ! -f "$TARGET_DIR/packraven/downloads.txt" ]; then
  curl -fL -o "$TARGET_DIR/server-pack.zip" \
    "https://mediafilez.forgecdn.net/files/10464/261/Fear-Nightfall-Remains-of-Chaos-v2-server.zip"
  unzip -qo "$TARGET_DIR/server-pack.zip" -d "$TARGET_DIR"
  rm -f "$TARGET_DIR/server-pack.zip"
fi

echo "=== [2/6] Downloading server mods (SHA-1 verified, 16x parallel) ==="
python3 - "$TARGET_DIR" <<'PY'
import concurrent.futures, hashlib, os, sys, urllib.request
base = sys.argv[1]
lines = [l.strip().split("\t") for l in open(os.path.join(base, "packraven/downloads.txt")) if l.strip()]
def fetch(item):
    sha, size, url, rel = item
    dst = os.path.join(base, rel)
    os.makedirs(os.path.dirname(dst), exist_ok=True)
    if os.path.exists(dst) and os.path.getsize(dst) == int(size):
        if hashlib.sha1(open(dst, "rb").read()).hexdigest() == sha:
            return "cached"
    req = urllib.request.Request(url, headers={"User-Agent": "turbo-forge/1.0"})
    data = urllib.request.urlopen(req, timeout=90).read()
    if hashlib.sha1(data).hexdigest() != sha:
        raise ValueError(f"SHA1 mismatch for {rel}")
    open(dst, "wb").write(data)
    return "ok"
with concurrent.futures.ThreadPoolExecutor(max_workers=16) as ex:
    results = list(ex.map(fetch, lines))
print(f"Mods ready: {results.count('ok')} downloaded, {results.count('cached')} cached")
PY

echo "=== [3/6] Installing Java runtimes (Temurin 17 for Forge installer, Oracle GraalVM 21 for runtime) ==="
mkdir -p "$TARGET_DIR/java"
if [ ! -x "$TARGET_DIR/java/graalvm-21/bin/java" ]; then
  mkdir -p "$TARGET_DIR/java/graalvm-21"
  curl -fL "https://download.oracle.com/graalvm/21/latest/graalvm-jdk-21_linux-x64_bin.tar.gz" \
    | tar -xz -C "$TARGET_DIR/java/graalvm-21" --strip-components=1
fi

if [ ! -f "$TARGET_DIR/libraries/net/minecraftforge/forge/1.20.1-47.4.20/unix_args.txt" ]; then
  if [ ! -x "$TARGET_DIR/java/temurin-17/bin/java" ]; then
    mkdir -p "$TARGET_DIR/java/temurin-17"
    curl -fL "https://github.com/adoptium/temurin17-binaries/releases/download/jdk-17.0.21.1%2B2/OpenJDK17U-jdk_x64_linux_hotspot_17.0.21.1_2.tar.gz" \
      | tar -xz -C "$TARGET_DIR/java/temurin-17" --strip-components=1
  fi
  (
    cd "$TARGET_DIR"
    rm -rf .install && mkdir -p .install
    ./java/temurin-17/bin/java -jar packraven/forge-1.20.1-47.4.20-installer.jar --installServer .install
    rm -rf libraries && mv .install/libraries libraries
    rm -rf .install
  )
fi

echo "=== [4/6] Stripping verified client-only bloat & adding Modrinth server perf mods ==="
while IFS= read -r jar; do
  jar="${jar%%#*}"
  jar="$(echo "$jar" | xargs)"
  [ -z "$jar" ] && continue
  rm -f "$TARGET_DIR/mods/$jar"
done < "$PRESET_DIR/client-only-strip.txt"

python3 - "$PRESET_DIR/extra-perf-mods.json" "$TARGET_DIR/mods" <<'PY'
import json, os, sys, urllib.request
cfg = json.load(open(sys.argv[1]))
mods_dir = sys.argv[2]
for m in cfg["mods"]:
    dst = os.path.join(mods_dir, m["filename"])
    if not os.path.exists(dst):
        print(f"Downloading {m['filename']}...")
        req = urllib.request.Request(m["url"], headers={"User-Agent": "turbo-forge/1.0"})
        open(dst, "wb").write(urllib.request.urlopen(req, timeout=60).read())
PY

echo "=== [5/6] Installing TurboForge native engine mod & tuned configs ==="
if [ -z "$TURBO_JAR" ]; then
  if [ -f "$ROOT_DIR/mod/build/libs/turbo-forge-0.1.0.jar" ]; then
    TURBO_JAR="$ROOT_DIR/mod/build/libs/turbo-forge-0.1.0.jar"
  fi
fi
if [ -n "$TURBO_JAR" ] && [ -f "$TURBO_JAR" ]; then
  cp -f "$TURBO_JAR" "$TARGET_DIR/mods/turbo-forge.jar"
  echo "Installed $TURBO_JAR -> $TARGET_DIR/mods/turbo-forge.jar"
else
  echo "Downloading latest turbo-forge-0.1.0.jar from GitHub Releases..."
  curl -fL -o "$TARGET_DIR/mods/turbo-forge.jar" \
    "https://github.com/chelokot/turbo-forge/releases/latest/download/turbo-forge-0.1.0.jar"
  echo "Installed $TARGET_DIR/mods/turbo-forge.jar"
fi

cp -f "$PRESET_DIR/user_jvm_args.txt" "$TARGET_DIR/user_jvm_args.txt"

python3 - "$TARGET_DIR" <<'PY'
from pathlib import Path
import re, sys
base = Path(sys.argv[1])
sc = base / "config/servercore.toml"
if sc.exists():
    txt = sc.read_text()
    txt = txt.replace("disable_spawn_chunks = false", "disable_spawn_chunks = true")
    txt = txt.replace("prevent_moving_into_unloaded_chunks = false", "prevent_moving_into_unloaded_chunks = true")
    txt = txt.replace("lobotomize_villagers = false", "lobotomize_villagers = true")
    txt = txt.replace("\tenabled = false", "\tenabled = true", 1)
    txt = txt.replace("target_mspt = 35", "target_mspt = 20")
    txt = txt.replace("max_chunk_tick_distance = 10", "max_chunk_tick_distance = 5")
    txt = txt.replace("max_mobcap = 1.0", "max_mobcap = 0.75")
    sc.write_text(txt)
dit = base / "config/does_it_tick-common.toml"
if dit.exists():
    txt = dit.read_text()
    txt = txt.replace("LivingEntitiesMaxHorizontalTickDistance = 64", "LivingEntitiesMaxHorizontalTickDistance = 48")
    txt = txt.replace("LivingEntitiesMaxVerticalTickDistance = 32", "LivingEntitiesMaxVerticalTickDistance = 24")
    dit.write_text(txt)
sm = base / "config/smoothchunk.json"
if sm.exists():
    txt = sm.read_text()
    txt = re.sub(r'"chunkSaveDelay"\s*:\s*\d+', '"chunkSaveDelay": 300', txt)
    txt = re.sub(r'"chunkUnloadLimit"\s*:\s*\d+', '"chunkUnloadLimit": 20', txt)
    sm.write_text(txt)
li = base / "config/lithium.properties"
if li.exists():
    li.write_text(
        "# TurboForge Radium/Lithium tuning (re-enables safe POI/AI/BE-sleep optimizations)\n"
        "mixin.block.hopper=false\n"
        "mixin.block.moving_block_shapes=false\n"
        "mixin.entity.collisions.suffocation=false\n"
    )
props = base / "server.properties"
if props.exists():
    lines = props.read_text().splitlines()
    kv = dict(l.split("=", 1) for l in lines if "=" in l and not l.startswith("#"))
    kv["view-distance"] = "7"
    kv["simulation-distance"] = "5"
    kv["sync-chunk-writes"] = "false"
    props.write_text("\n".join(f"{k}={v}" for k, v in kv.items()) + "\n")
PY

echo "=== [6/6] Writing start.sh & pregen.sh ==="
cat > "$TARGET_DIR/start.sh" <<'START'
#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
if [ ! -f eula.txt ]; then
  echo "eula=true" > eula.txt
fi
exec ./java/graalvm-21/bin/java @user_jvm_args.txt @libraries/net/minecraftforge/forge/1.20.1-47.4.20/unix_args.txt nogui "$@"
START
chmod +x "$TARGET_DIR/start.sh"

echo ""
echo "Setup complete in: $TARGET_DIR"
echo "1. Start server:   cd $TARGET_DIR && ./start.sh"
echo "2. Recommended (run once in server console before players join to eliminate live worldgen lag):"
echo "   chunky world minecraft:overworld && chunky radius 1500 && chunky start"
echo "   chunky world minecraft:the_nether && chunky radius 600 && chunky start"
echo "   chunky world minecraft:the_end && chunky radius 800 && chunky start"
