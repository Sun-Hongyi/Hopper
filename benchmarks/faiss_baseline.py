"""
FAISS HNSW baseline for comparison with Hopper, using the same dataset, settings and k.

Setup:   pip install faiss-cpu numpy
Run:     python benchmarks/faiss_baseline.py data/siftsmall
         python benchmarks/faiss_baseline.py data/sift --m 16 --efc 200

Runs single-threaded and searches one query at a time, the same way Hopper's
benchmark does, so the comparison is fair.
"""
import argparse
import os
import time

import faiss
import numpy as np

K = 10
EF_VALUES = [10, 20, 40, 80, 120, 200, 400]


def read_fvecs(path):
    raw = np.fromfile(path, dtype=np.int32)
    dim = raw[0]
    return raw.reshape(-1, dim + 1)[:, 1:].copy().view(np.float32)


def read_ivecs(path):
    raw = np.fromfile(path, dtype=np.int32)
    dim = raw[0]
    return raw.reshape(-1, dim + 1)[:, 1:].copy()


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("dataset", help="folder such as data/siftsmall or data/sift")
    parser.add_argument("--m", type=int, default=16)
    parser.add_argument("--efc", type=int, default=200)
    args = parser.parse_args()

    name = os.path.basename(os.path.normpath(args.dataset))
    base = read_fvecs(os.path.join(args.dataset, f"{name}_base.fvecs"))
    queries = read_fvecs(os.path.join(args.dataset, f"{name}_query.fvecs"))
    truth = read_ivecs(os.path.join(args.dataset, f"{name}_groundtruth.ivecs"))
    print(f"{len(base):,} base vectors, {len(queries):,} queries, dimension {base.shape[1]}")
    print(f"Settings: m = {args.m}, efConstruction = {args.efc}, k = {K}, threads = 1\n")

    faiss.omp_set_num_threads(1)  # single-threaded, like Hopper

    index = faiss.IndexHNSWFlat(base.shape[1], args.m)
    index.hnsw.efConstruction = args.efc
    start = time.perf_counter()
    index.add(base)
    build = time.perf_counter() - start
    print(f"Build: {build:.1f} s ({len(base) / build:,.0f} vectors/s)\n")

    print("| ef | Recall@10 | Queries/s | p50 (ms) | p99 (ms) |")
    print("|---|---|---|---|---|")
    rows = ["ef,recall_at_10,qps,p50_ms,p99_ms"]
    for ef in EF_VALUES:
        index.hnsw.efSearch = ef
        for _ in range(2):  # warm-up
            index.search(queries, K)

        latencies = np.empty(len(queries))
        found = 0
        total_start = time.perf_counter()
        for i in range(len(queries)):
            t = time.perf_counter()
            _, ids = index.search(queries[i : i + 1], K)
            latencies[i] = time.perf_counter() - t
            found += len(set(ids[0]) & set(truth[i][:K]))
        seconds = time.perf_counter() - total_start

        recall = found / (len(queries) * K)
        qps = len(queries) / seconds
        p50 = np.percentile(latencies, 50) * 1000
        p99 = np.percentile(latencies, 99) * 1000
        print(f"| {ef} | {recall * 100:.2f}% | {qps:,.0f} | {p50:.3f} | {p99:.3f} |")
        rows.append(f"{ef},{recall:.4f},{qps:.1f},{p50:.4f},{p99:.4f}")

    os.makedirs("results", exist_ok=True)
    out = os.path.join("results", f"faiss-{name}-m{args.m}-efc{args.efc}.csv")
    with open(out, "w") as f:
        f.write("\n".join(rows) + "\n")
    print(f"\nSaved {out}")


if __name__ == "__main__":
    main()
