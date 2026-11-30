"""
Plots Hopper vs FAISS: recall@10 against queries/sec (the standard ANN benchmark chart).

Setup:  pip install matplotlib   (inside the same .venv as FAISS)
Run:    python benchmarks/plot_results.py                 # uses the SIFT1M results
        python benchmarks/plot_results.py siftsmall       # or another dataset name

Reads   results/<dataset>-m16-efc200.csv          (from ./gradlew benchmark)
        results/faiss-<dataset>-m16-efc200.csv    (from benchmarks/faiss_baseline.py)
Writes  docs/recall-vs-qps-<dataset>.png
"""
import csv
import os
import sys

import matplotlib

matplotlib.use("Agg")  # draw to a file, no window needed
import matplotlib.pyplot as plt


def load(path):
    with open(path) as f:
        rows = list(csv.DictReader(f))
    ef = [int(r["ef"]) for r in rows]
    recall = [float(r["recall_at_10"]) * 100 for r in rows]
    qps = [float(r["qps"]) for r in rows]
    return ef, recall, qps


def main():
    dataset = sys.argv[1] if len(sys.argv) > 1 else "sift"
    suffix = "m16-efc200"
    hopper_path = os.path.join("results", f"{dataset}-{suffix}.csv")
    faiss_path = os.path.join("results", f"faiss-{dataset}-{suffix}.csv")

    fig, ax = plt.subplots(figsize=(8, 5))
    for path, label, marker in [(hopper_path, "Hopper (Java)", "o"), (faiss_path, "FAISS (C++)", "s")]:
        if not os.path.exists(path):
            print(f"missing {path}, skipping {label}")
            continue
        ef, recall, qps = load(path)
        ax.plot(recall, qps, marker=marker, linewidth=2, label=label)
        if label.startswith("Hopper"):
            for e, r, q in zip(ef, recall, qps):
                ax.annotate(f"ef={e}", (r, q), textcoords="offset points", xytext=(6, 6), fontsize=8)

    ax.set_yscale("log")
    ax.set_xlabel("Recall@10 (%)  →  more accurate")
    ax.set_ylabel("Queries per second (log scale)  →  faster")
    name = "SIFT1M" if dataset == "sift" else dataset
    ax.set_title(f"Recall vs speed on {name} (m=16, efConstruction=200, 1 thread)")
    ax.grid(True, which="both", alpha=0.3)
    ax.legend()

    os.makedirs("docs", exist_ok=True)
    out = os.path.join("docs", f"recall-vs-qps-{dataset}.png")
    fig.tight_layout()
    fig.savefig(out, dpi=150)
    print(f"Saved {out}")


if __name__ == "__main__":
    main()
