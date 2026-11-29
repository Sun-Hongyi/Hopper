# Hopper

**A vector database built from scratch in Java**, using an HNSW index for fast approximate nearest-neighbour search, benchmarked on SIFT1M.

> 🚧 **Work in progress.** Phase 1 (foundation) is complete; HNSW is in development.

## What is this?

Hopper stores vectors (lists of numbers, e.g. from an embedding model) and finds the ones closest to a query vector. The goal is fast, accurate similarity search, the core of semantic search, recommendations and RAG systems.

Everything is implemented from scratch: the distance function, the storage, the search algorithms and the dataset loader. No vector-search libraries are used inside the engine. FAISS will be used **only** as an external benchmark for comparison.

## Status

| Phase | Description | Status |
|---|---|---|
| 1 | Foundation: distance, storage, brute-force search, dataset loader, recall | ✅ Done |
| 2 | HNSW index (search-layer, insert, multi-layer search, neighbour selection) | 🚧 In progress |
| 3 | Benchmarks on SIFT1M + FAISS comparison | ⏳ Planned |
| 4 | Persistence: snapshots, write-ahead log, crash recovery | ⏳ Planned |
| 5 | REST API (Spring Boot), concurrency, metadata filtering | ⏳ Planned |
| 6 | Full-stack demo (React), Docker, CI/CD, AWS deployment | ⏳ Planned |

## What's built so far

- **`Distance`**: squared Euclidean (L2) distance. The square root is skipped because it doesn't change which vector is closest, and this function runs millions of times per benchmark.
- **`FlatVectors`**: stores all vectors in **one contiguous `float[]`** (vector `id` starts at `id × dimension`). It grows by doubling. A primitive array avoids per-number object overhead (`List<Float>` would use ~5× the memory) and keeps data cache-friendly.
- **`BruteForceIndex`**: exact k-nearest-neighbour search. It checks every vector and keeps the best k with a **max-heap** (O(n log k)). It is used as the correctness reference ("answer key") for HNSW, and as the speed baseline.
- **`VecsReader`**: loads `.fvecs` / `.ivecs` benchmark files (little-endian binary).
- **`Recall`**: recall@k, the fraction of the true top-k neighbours a search returns.
- **`SearchResult`**: `(id, distance)` record returned by searches.

**Verified on real data:** brute-force search returns exactly the official top-10 neighbours for all 100 queries in the siftsmall ground truth (10,000 × 128-d vectors).

## Design decisions

- **Java 21+**, no external runtime dependencies in the engine.
- **`float` (32-bit)**: matches the dataset and typical embedding models, and uses half the memory of `double`.
- **Squared L2 distance**: same ranking as L2, and cheaper to compute.
- **Flat primitive storage**: one allocation, fewer objects for the garbage collector, sequential memory access.

## Project structure

```
src/main/java/com/hopper/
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

Datasets are git-ignored. SIFT comes from the [Texmex corpus](http://corpus-texmex.irisa.fr/).

## Roadmap

- [x] Distance, storage, brute-force search, dataset loader, recall
- [ ] HNSW index, target recall@10 ≥ 95% on siftsmall
- [ ] SIFT1M benchmarks: build time, QPS, p50/p99 latency, memory, recall-vs-speed curve
- [ ] Comparison with FAISS on the same machine
- [ ] Persistence and crash recovery
- [ ] REST API, concurrency, metadata filtering
- [ ] Full-stack semantic-search demo, deployed on AWS

## References

- Malkov & Yashunin, *Efficient and robust approximate nearest neighbor search using Hierarchical Navigable Small World graphs* ([arXiv:1603.09320](https://arxiv.org/abs/1603.09320))
- Jégou et al., Texmex SIFT datasets
