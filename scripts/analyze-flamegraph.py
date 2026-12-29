#!/usr/bin/env python3
"""Parse async-profiler collapsed stacks with automatic Forge 1.20.1 SRG->Mojang demangling."""
import collections
import glob
import json
import re
import sys
from pathlib import Path


def load_srg_map() -> dict[str, str]:
    srg: dict[str, str] = {}
    root = Path(__file__).resolve().parent.parent
    patterns = [
        str(root / "bench-mod/build/createMcpToSrg/*.tsrg"),
        str(root / "mod/build/createMcpToSrg/*.tsrg"),
    ]
    for pat in patterns:
        for p in glob.glob(pat):
            with open(p, "r", encoding="utf-8", errors="replace") as f:
                for line in f:
                    parts = line.strip().split()
                    if len(parts) >= 3 and parts[2].startswith("m_"):
                        srg[parts[2]] = parts[0]
            if srg:
                return srg
    return srg


def analyze(path: Path, out_json: Path | None = None):
    srg = load_srg_map()
    srg_re = re.compile(r"(m_\d+_)")

    def demangle(fr: str) -> str:
        if not srg:
            return fr
        return srg_re.sub(lambda m: srg.get(m.group(1), m.group(1)), fr)

    total = 0
    srv = 0
    workers = 0
    gc = 0
    srv_self = collections.Counter()
    srv_incl = collections.Counter()
    srv_mods = collections.Counter()
    wrk_incl = collections.Counter()

    with path.open("r", encoding="utf-8", errors="replace") as f:
        for line in f:
            line = line.strip()
            if not line:
                continue
            try:
                stack_str, cnt_str = line.rsplit(" ", 1)
                cnt = int(cnt_str)
            except ValueError:
                continue
            frames = [demangle(fr) for fr in stack_str.split(";")]
            total += cnt

            is_srv = any(
                "MinecraftServer.runServer" in fr
                or "MinecraftServer.tickServer" in fr
                or "DedicatedServer" in fr
                for fr in frames
            )
            is_wrk = any("ForkJoinWorkerThread" in fr for fr in frames) and not is_srv
            is_gc = any("G1" in fr or "GCThread" in fr or "GangWorker" in fr for fr in frames)

            if is_gc:
                gc += cnt
            if is_srv:
                srv += cnt
                srv_self[frames[-1]] += cnt
                seen_f = set()
                seen_m = set()
                for fr in frames:
                    if fr not in seen_f:
                        seen_f.add(fr)
                        srv_incl[fr] += cnt
                    if "/" in fr and not fr.startswith((
                        "net/minecraft/", "net/minecraftforge/", "java/", "jdk/", "sun/",
                        "io/netty/", "it/unimi/", "com/google/", "com/mojang/", "org/apache/", "cpw/",
                    )):
                        pkg = "/".join(fr.split("/")[:3])
                        if pkg not in seen_m:
                            seen_m.add(pkg)
                            srv_mods[pkg] += cnt
            elif is_wrk:
                workers += cnt
                seen_f = set()
                for fr in frames:
                    if fr not in seen_f:
                        seen_f.add(fr)
                        wrk_incl[fr] += cnt

    print(f"=== ASYNC-PROFILER ANALYSIS: {path.name} (SRG mappings: {len(srg)}) ===")
    print(f"Total: {total:,} | Server thread: {srv:,} ({100*srv/max(total,1):.1f}%) | Workers: {workers:,} ({100*workers/max(total,1):.1f}%) | GC: {gc:,} ({100*gc/max(total,1):.1f}%)\n")

    print("--- SERVER THREAD: Top 20 Mod Packages (Inclusive %) ---")
    for pkg, c in srv_mods.most_common(20):
        print(f"  {100*c/max(srv,1):5.1f}% ({c:6d})  {pkg}")

    print("\n--- SERVER THREAD: Top 25 Subsystems (Inclusive %) ---")
    skip = (
        "java/lang/Thread", "net/minecraft/server/MinecraftServer.runServer",
        "net/minecraft/server/MinecraftServer.tickServer", "net/minecraft/server/MinecraftServer.tickChildren",
        "net/minecraft/server/MinecraftServer.lambda", "net/minecraft/server/MinecraftServer$$Lambda",
        "net/minecraft/util/thread/BlockableEventLoop", "java/lang/invoke", "jdk/internal/",
    )
    shown = 0
    for fr, c in srv_incl.most_common(200):
        if any(fr.startswith(p) for p in skip) or fr.startswith("["):
            continue
        print(f"  {100*c/max(srv,1):5.1f}% ({c:6d})  {fr}")
        shown += 1
        if shown >= 25:
            break

    if out_json:
        out_json.write_text(json.dumps({
            "total_samples": total,
            "server_samples": srv,
            "worker_samples": workers,
            "gc_samples": gc,
            "server_mods": [{"pkg": p, "samples": c, "pct": round(100.0*c/max(srv,1), 2)} for p, c in srv_mods.most_common(25)],
            "server_self": [{"frame": fr, "samples": c, "pct": round(100.0*c/max(srv,1), 2)} for fr, c in srv_self.most_common(30)],
            "server_incl": [{"frame": fr, "samples": c, "pct": round(100.0*c/max(srv,1), 2)} for fr, c in srv_incl.most_common(100) if not any(fr.startswith(p) for p in skip)][:35],
        }, indent=2))


if __name__ == "__main__":
    if len(sys.argv) < 2:
        print("Usage: analyze-flamegraph.py <collapsed.txt> [out.json]")
        sys.exit(1)
    analyze(Path(sys.argv[1]), Path(sys.argv[2]) if len(sys.argv) > 2 else None)
