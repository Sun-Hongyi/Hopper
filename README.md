# Hopper

**A vector database built from scratch in Java**, using an HNSW index for fast approximate nearest-neighbour search, benchmarked on SIFT1M.

> 🚧 **Work in progress.** Phases 1 (foundation) and 2 (HNSW index) are complete: **99.8% recall@10 on siftsmall**. SIFT1M benchmarks are next.

## What is this?

Hopper stores vectors (lists of numbers, e.g. from an embedding model) and finds the ones closest to a query vector. The goal is fast, accurate similarity search, the core of semantic search, recommendations and RAG systems.

Everything is implemented from scratch: the distance function, the storage, the search algorithms and the dataset loader. No vector-search libraries are used inside the engine. FAISS will be used **only** as an external benchmark for comparison.

## Status

| Phase | Description | Status |
|---|---|---|
| 1 | Foundation: distance, storage, brute-force search, dataset loader, recall | ✅ Done |
| 2 | HNSW index: search-layer, insert, multi-layer search, heuristic neighbour selection | ✅ Done |
| 3 | Benchmarks on SIFT1M + FAISS comparison | 🚧 Next |
| 4 | Persistence: snapshots, write-ahead log, crash recovery | ⏳ Planned |
| 5 | REST API (Spring Boot), concurrency, metadata filtering | ⏳ Planned |
| 6 | Full-stack demo (React), Docker, CI/CD, AWS deployment | ⏳ Planned |

## First results

**siftsmall** (10,000 × 128-d base vectors, 100 queries), `m = 16`, `efConstruction = 200`, checked against the official ground truth:

| ef | Recall@10 |
|---|---|
| 10 | 93.4% |
| 50 | 99.6% |
| 100 | 99.8% |

`ef` is the speed/accuracy dial: a larger `ef` explores more of the graph, so it gets higher recall but takes longer per query. Proper throughput and latency numbers (with JVM warm-up and percentiles) will come from the SIFT1M benchmarks in phase 3.

**What I learned:** the simple neighbour selection (link each new vector to its `m` closest) scored well on random data but underperformed on SIFT. SIFT is **clustered**, so a node's closest neighbours all sit in the same cluster, clusters become poorly connected, and searches get stuck in the wrong region. Implementing the paper's **heuristic neighbour selection** (Algorithm 4) fixed this. It only keeps a candidate if it's closer to the new vector than to any neighbour already chosen, so links spread out in different directions and clusters stay connected.

## What's built

- **`HnswIndex`**: the Hierarchical Navigable Small World index, implementing all four algorithms from the paper:
  - **SEARCH-LAYER**: greedy best-first search on one layer. It uses a **min-heap** of candidates to explore, a bounded **max-heap** of the best `ef` results found so far, and a visited set, and stops early when the closest unexplored candidate is worse than the worst result.
  - **K-NN-SEARCH**: greedy hops (`ef = 1`) down the sparse upper layers, then a careful search on layer 0.
  - **INSERT**: assigns each vector a random top layer (exponentially fewer nodes per layer), finds its neighbours on each layer it lives on, and links them in both directions. A neighbour that goes over its link limit is pruned back.
  - **SELECT-NEIGHBOURS**: the heuristic described above.
  - Links are stored in fixed-capacity `int[]` arrays per layer (`m` on upper layers, `2m` on layer 0). A seeded RNG makes graph builds reproducible.
- **`Distance`**: squared Euclidean (L2) distance. The square root is skipped because it doesn't change which vector is closest, and this function runs millions of times per benchmark.
- **`FlatVectors`**: stores all vectors in **one contiguous `float[]`** (vector `id` starts at `id × dimension`). It grows by doubling. A primitive array avoids per-number object overhead (`List<Float>` would use ~5× the memory) and keeps data cache-friendly.
- **`BruteForceIndex`**: exact k-nearest-neighbour search. It checks every vector and keeps the best k with a **max-heap** (O(n log k)). It is used as the correctness reference ("answer key") for HNSW, and as the speed baseline.
- **`VecsReader`**: loads `.fvecs` / `.ivecs` benchmark files (little-endian binary).
- **`Recall`**: recall@k, the fraction of the true top-k neighbours a search returns.
- **`SearchResult`**: `(id, distance)` record returned by searches.

## Testing

46 JUnit 5 tests, including:

- **Brute force vs official ground truth:** returns exactly the official top-10 neighbours for all 100 siftsmall queries.
- **SEARCH-LAYER on hand-built graphs:** a chain graph traced by hand, and a fully connected graph where the result must equal brute force exactly.
- **HNSW vs brute force on random data:** recall@10 ≥ 95%, and a larger `ef` must never give lower recall.
- **HNSW on siftsmall:** recall@10 ≥ 95% at `ef = 100` (measured: 99.8%).
- **Bug-injection check:** removing the reverse link in INSERT drops recall to 0% and fails 4 tests, which confirms the tests catch real graph bugs.

## Design decisions

- **Java 21+**, no external runtime dependencies in the engine.
- **`float` (32-bit)**: matches the dataset and typical embedding models, and uses half the memory of `double`.
- **Squared L2 distance**: same ranking as L2, and cheaper to compute.
- **Flat primitive storage**: one allocation, fewer objects for the garbage collector, sequential memory access.
- **Fixed-capacity link arrays**: HNSW caps links per node, so each node's neighbour lists are plain `int[]` arrays that never need to grow.
- **Heuristic neighbour selection**: needed for good recall on clustered, real-world data (see above).

## Project structure

```
src/main/java/com/hopper/
  HnswIndex.java         HNSW index: search-layer, insert, k-NN search, neighbour selection
  Distance.java          squared L2 distance
  FlatVectors.java       contiguous vector storage
  SearchResult.java      (id, distance) result
  BruteForceIndex.java   exact k-NN search (reference implementation)
  VecsReader.java        .fvecs / .ivecs dataset reader
  Recall.java            recall@k evaluation
src/test/java/com/hopper/
  …                      JUnit 5 tests for every class
```

## Getting started

**Requirements:** Java 21+ (the wrapper downloads Gradle automatically)

```bash
git clone https://github.com/YOUR-USERNAME/hopper-vectordb.git
cd hopper-vectordb
./gradlew test
```

### Dataset (optional, for the real-data tests)

Tests that use SIFT are skipped automatically if the data isn't present. To enable them:

```bash
mkdir -p data && cd data
curl -O ftp://ftp.irisa.fr/local/texmex/corpus/siftsmall.tar.gz
tar -xzf siftsmall.tar.gz
```

To see the HNSW results on siftsmall:

```bash
./gradlew test --tests HnswSiftTest --info | grep siftsmall
```

Datasets are git-ignored. SIFT comes from the [Texmex corpus](http://corpus-texmex.irisa.fr/).

## Roadmap

- [x] Distance, storage, brute-force search, dataset loader, recall
- [x] HNSW index, target recall@10 ≥ 95% on siftsmall (achieved 99.8%)
- [ ] SIFT1M benchmarks: build time, QPS, p50/p99 latency, memory, recall-vs-speed curve
- [ ] Comparison with FAISS on the same machine
- [ ] Performance: read vectors straight from the flat array (no copies), primitive visited set
- [ ] Persistence and crash recovery
- [ ] REST API, concurrency, metadata filtering
- [ ] Full-stack semantic-search demo, deployed on AWS

## References

- Malkov & Yashunin, *Efficient and robust approximate nearest neighbor search using Hierarchical Navigable Small World graphs* ([arXiv:1603.09320](https://arxiv.org/abs/1603.09320))
- Jégou et al., Texmex SIFT datasets
