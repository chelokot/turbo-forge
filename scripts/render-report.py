#!/usr/bin/env python3
"""Generate comparison Markdown table and SVG bar charts from benchmark result.json files."""
import json
import sys
from pathlib import Path


def load_results(results_dir: Path) -> list[tuple[str, dict]]:
    order = [
        ("baseline-clean-4core", "Baseline (4c i9-11900K, cold world)"),
        ("baseline-clean-i5", "Baseline (i5-6500T, cold world)"),
        ("opt-v2-livegen-i5", "TurboForge v2 (i5-6500T, cold world)"),
        ("baseline-pregen-i5", "Baseline + Pregen only (i5-6500T)"),
        ("opt-v2-pregen-i5", "TurboForge v2 + Pregen (i5-6500T)"),
        ("opt-v3-pregen-i5", "TurboForge v3 + Pregen (i5-6500T)"),
    ]
    out = []
    seen = set()
    for key, label in order:
        p = results_dir / key / "result.json"
        if p.exists():
            out.append((label, json.loads(p.read_text())))
            seen.add(key)
    for sub in sorted(results_dir.iterdir()):
        if sub.is_dir() and sub.name not in seen and (sub / "result.json").exists():
            out.append((sub.name, json.loads((sub / "result.json").read_text())))
    return out


def render_markdown(rows: list[tuple[str, dict]]) -> str:
    base_i5 = next((d for lbl, d in rows if "Baseline (i5-6500T, cold" in lbl), rows[0][1])
    base_mspt = base_i5["mean_mspt"]
    lines = [
        "| Configuration | Mean MSPT | p50 MSPT | p95 MSPT | p99 MSPT | Max MSPT | Eff. TPS | Speedup vs i5 Base | Peak RSS | GC Time |",
        "|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|",
    ]
    for label, d in rows:
        sp = base_mspt / max(d["mean_mspt"], 0.001)
        lines.append(
            f"| {label} | **{d['mean_mspt']:.2f} ms** | {d['p50_mspt']:.2f} ms | {d['p95_mspt']:.1f} ms | "
            f"{d['p99_mspt']:.1f} ms | {d['max_mspt']:.1f} ms | **{d['effective_tps']:.2f}** | "
            f"**{sp:.1f}x** | {d['peak_rss_mb']} MB | {d['gc_time_ms']} ms |"
        )
    return "\n".join(lines)


def main():
    results_dir = Path(sys.argv[1]) if len(sys.argv) > 1 else Path(".bench/results")
    rows = load_results(results_dir)
    if not rows:
        print("No benchmark results found.")
        sys.exit(1)
    print(render_markdown(rows))


if __name__ == "__main__":
    main()
