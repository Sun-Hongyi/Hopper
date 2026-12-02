# Hopper

![Tests](https://github.com/Sun-Hongyi/Hopper/actions/workflows/test.yml/badge.svg)

**A vector database built from scratch in Java**, using an HNSW index for fast approximate nearest-neighbour search, served over a REST API (Spring Boot) with crash-safe persistence, and a semantic-search demo deployed on AWS.

**Live demo: [http://52.62.9.125](http://52.62.9.125)** — search 7,600 news articles by meaning. (Hosted on AWS free-tier credits, so it may be offline; see the screenshot below.)

On **SIFT1M** (1M × 128-d vectors), Hopper reaches **97.5% recall@10 at 4,663 queries/sec**, **217× faster than exact brute-force search**, with **recall matching FAISS within 0.7 percentage points** at every setting and throughput **within ~2.3× of FAISS** (single-threaded, same machine, same parameters).

![Hopper semantic search demo](docs/demo.png)

## What is this?

Hopper stores vectors (lists of numbers, e.g. from an embedding model) and finds the ones closest to a query vector. The goal is fast, accurate similarity search, the core of semantic search, recommendations and RAG systems.

Everything is implemented from scratch: the distance function, the storage, the search algorithms and the dataset loader. No vector-search libraries are used inside the engine. FAISS is used **only** as an external benchmark for comparison.

## Semantic search demo

Type a question in plain English and Hopper returns the stored texts closest in **meaning**, even when they share no words with the query:

| Query | Top result |
|---|---|
| "dog behaviour advice" | "Tips for training a new puppy" |
| "oil prices going up" | "After Steep Drop, Price of Oil Rises…", "Oil prices surge to a new high…" |
| "rocket launch into space" | "Russian rocket carrying Russian-U.S. crew blasts off for space station…" |

**How it works:**

```
text ──► all-MiniLM-L6-v2 (ONNX Runtime, in Java) ──► 384 numbers ──► Hopper's HNSW index ──► nearest texts
```

- **Embeddings run locally inside the Java server** with ONNX Runtime and a Hugging Face tokenizer: no Python, no external API, no API key. Text is tokenized, run through the model, mean-pooled into one vector and normalised to length 1.
- **No engine changes were needed for text.** For unit-length vectors, squared L2 distance = 2 − 2·cosine similarity, so the existing L2-based HNSW index ranks results exactly as cosine similarity would.
- **Demo data:** the AG News test set, 7,600 news articles (world, sports, business, sci/tech), loaded through the public API (`./gradlew loadDemo`) so the demo data takes the same path as real users: embed → write-ahead log → index → snapshot.

```mermaid
flowchart LR
    U[Browser: React UI] -->|HTTP| G
    subgraph AWS[AWS EC2 t3.micro · Docker container]
        G[WriteGuard: API key for writes] --> C[REST controllers]
        C --> E[EmbeddingService: MiniLM via ONNX Runtime]
        C --> M[CollectionManager]
        M --> K[Collection: HNSW index + texts]
        K --> V[(Docker volume: snapshots + write-ahead log)]
    end
```

## Status

| Phase | Description | Status |
|---|---|---|
| 1 | Foundation: distance, storage, brute-force search, dataset loader, recall | ✅ Done |
| 2 | HNSW index: search-layer, insert, multi-layer search, heuristic neighbour selection | ✅ Done |
| 3 | Benchmarks on SIFT1M, performance work, FAISS comparison | ✅ Done |
| 4 | Persistence: crash-safe snapshots, validated loads | ✅ Done |
| 5 | REST API (Spring Boot): named collections, add/search, error handling, concurrency, snapshots + write-ahead log | ✅ Done |
| 6 | Semantic search: local text embeddings, text storage, React UI, Docker, AWS deployment | ✅ Done |

## Results: SIFT1M

1,000,000 base vectors, 10,000 queries, 128 dimensions. `m = 16`, `efConstruction = 200`, k = 10.
Single thread, one query at a time, JVM warmed up before timing. Recall is measured against the official ground truth. Apple Silicon MacBook Pro, Java 25.

### Hopper vs FAISS vs brute force

![Recall vs speed on SIFT1M](docs/recall-vs-qps-sift.png)

| ef | Hopper recall@10 | FAISS recall@10 | Hopper queries/s | FAISS queries/s | Hopper p99 (ms) | Hopper vs brute force |
|---|---|---|---|---|---|---|
| 10 | 70.93% | 71.57% | 21,665 | 47,631 | 0.076 | 1,009× |
| 20 | 83.98% | 84.60% | 14,081 | 31,366 | 0.110 | 656× |
| 40 | 92.76% | 93.36% | 7,365 | 18,443 | 0.488 | 343× |
| **80** | **97.48%** | **97.75%** | **4,663** | **10,858** | **0.292** | **217×** |
| 120 | 98.80% | 98.90% | 3,333 | 7,447 | 0.397 | 155× |
| 200 | 99.54% | 99.59% | 2,159 | 4,607 | 0.613 | 101× |
| 400 | 99.86% | 99.88% | 1,145 | 2,282 | 1.257 | 53× |

| | Hopper | FAISS |
|---|---|---|
| Build time (1M vectors) | 435 s | 189 s |
| Index memory | ~721 MB | – |
| Exact brute force | 21.5 queries/s | – |

**Reading the results**

- **`ef` is the speed/accuracy dial.** A higher `ef` explores more of the graph, so recall goes up and throughput goes down.
- **HNSW scales; brute force doesn't.** On siftsmall (10k vectors), HNSW was up to 28× faster than brute force. On SIFT1M (100× more data), brute force became ~100× slower while HNSW slowed only a few times, so the speed-up grew to 217× at 97.5% recall.
- **The recall matches FAISS's.** At every `ef`, Hopper's recall is within 0.7 percentage points of FAISS's. The graphs are built to the same quality, which is a strong check that the implementation is correct.
- **The throughput gap (~2–2.5×) has known causes:**
  1. **SIMD:** FAISS computes distances with vectorised C++ instructions, while Hopper's distance loop handles one number per step.
  2. **Allocation:** Hopper's search heaps hold a `SearchResult` object per candidate, while FAISS uses primitive arrays.
  3. **Language/runtime:** C++ gives tighter control of memory layout and has no garbage collector.

  Each of these is a possible next optimisation (e.g. Java's Vector API for SIMD, primitive heaps).

### siftsmall (10k vectors, 100 queries)

| ef | Hopper recall@10 | FAISS recall@10 | Hopper queries/s | FAISS queries/s |
|---|---|---|---|---|
| 10 | 93.40% | 91.70% | 52,137 | 139,868 |
| 40 | 99.60% | 99.40% | 25,988 | 51,656 |
| 120 | 100.00% | 100.00% | 11,683 | 23,181 |

## Persistence

`HnswIndex.save(path)` writes the whole index (settings, vectors, graph links) to one binary file, and `HnswIndex.load(path)` reads it back.

| SIFT1M (1M × 128-d) | |
|---|---|
| Index file size | 580 MB |
| Save | 0.3 s |
| Load | 0.5–0.9 s (0.9 s on a separate run) |
| Rebuild from scratch | 445 s |
| **Load vs rebuild** | **~500× faster** (using the slower 0.9 s load) |

After loading, recall at every `ef` was **identical to the last decimal** to the freshly built index.

- **Crash-safe saves:** the index is written to a temporary file and then atomically renamed, so a crash mid-save leaves either the old file or the new one, never a half-written file.
- **Validated loads:** a magic number, format version, and range checks on every level and link mean a wrong, truncated or corrupted file fails with a clear error instead of producing a broken graph.
- **Exact continuation:** the seed is stored and the random level generator is replayed on load, so adding vectors after a load builds exactly the same graph as never having saved (covered by a test).
- **Fast I/O:** vectors are written and read in 1 MB chunks rather than one number at a time.

## REST API

Run the server (port 8080):

```bash
./gradlew bootRun
```

| Method | Path | Body | Response |
|---|---|---|---|
| `GET` | `/health` | – | `{"status":"ok"}` |
| `POST` | `/collections` | `{"name":"docs","dimension":3}` | `201` + collection info |
| `GET` | `/collections` | – | all collections |
| `GET` | `/collections/{name}` | – | `{"name":"docs","dimension":3,"size":4}` |
| `POST` | `/collections/{name}/vectors` | `{"vectors":[[1,0,0],[0,1,0]]}` | `201` + `{"ids":[0,1]}` |
| `POST` | `/collections/{name}/search` | `{"vector":[1,0.1,0],"k":2}` (`"ef"` optional) | `{"results":[{"id":0,"distance":0.01,"text":null}, …]}` |
| `POST` | `/collections/{name}/documents` | `{"texts":["How to bake bread","Stock market news"]}` | `201` + `{"ids":[0,1]}` (embeds each text, stores vector + text) |
| `POST` | `/collections/{name}/query` | `{"text":"homemade loaf recipe","k":3}` (`"ef"` optional) | `{"results":[{"id":0,"distance":0.82,"text":"How to bake bread"}, …]}` |

`/vectors` also accepts an optional `"texts"` list alongside the vectors. Text endpoints need a collection with dimension 384 (the model's output size).

Example:

```bash
curl -X POST localhost:8080/collections -H "Content-Type: application/json" \
  -d '{"name":"docs","dimension":3}'

curl -X POST localhost:8080/collections/docs/vectors -H "Content-Type: application/json" \
  -d '{"vectors":[[1,0,0],[0,1,0],[0,0,1],[1,1,0]]}'

curl -X POST localhost:8080/collections/docs/search -H "Content-Type: application/json" \
  -d '{"vector":[1,0.1,0],"k":2}'
# {"results":[{"id":0,"distance":0.010000001},{"id":3,"distance":0.80999994}]}
```

**Errors** return JSON `{"error": "..."}` with the right status code: `404` unknown collection, `409` name already taken, `400` bad input (wrong dimension, `k ≤ 0`, missing fields, unsafe name), `401` write without a valid API key, `503` embedding model not available.

**Design:**
- **Engine stays a library.** `com.hopper` has no Spring dependency. All web code lives in `com.hopper.server`.
- **Concurrency:** each collection is guarded by its own lock, so requests to one collection run one at a time while different collections run in parallel. The collection map is a `ConcurrentHashMap`.
- **All-or-nothing batches:** every vector in a batch is checked before any is added, so a bad vector can't leave a batch half-inserted.
- **Safe names:** collection names become filenames, so only `[A-Za-z0-9_-]` is allowed, which blocks path traversal (`../`).
- **Protected writes:** when `HOPPER_WRITE_TOKEN` is set, every request that changes data needs a matching `X-Api-Key` header (compared in constant time); searching stays open. A Spring `HandlerInterceptor` enforces this for all endpoints, treating anything that isn't a read as a write, so new endpoints are protected by default. With no token set (local development, tests) everything is open.
- **Lazy model loading:** the embedding model loads on the first text request, not at startup, so the server (and CI, which doesn't have the 90 MB model) runs without it; text endpoints return `503` until it's available.
- **Embedding happens outside the collection lock**, so the slow part (running the model) doesn't block other requests to the same collection.

### Durability: snapshots + write-ahead log

Each collection is stored as `<name>.hnsw` (index snapshot), `<name>.text` (texts snapshot) and `<name>.wal` (write-ahead log) in `data/collections/` (configurable with `hopper.data-dir`).

- **Write-ahead:** every batch is appended to the log and `fsync`ed **before** it is added to the in-memory index, so a vector that was acknowledged is on disk.
- **Recovery:** on startup, each collection loads its snapshot and replays the log on top. Because the RNG seed is stored, replaying builds exactly the same graph.
- **Snapshots** are written on clean shutdown and after recovery; the log is then emptied.
- **Torn writes:** a half-written entry at the end of the log (crash mid-write) is ignored; that request was never acknowledged.
- **No duplicates:** each log entry stores the id its batch starts at, so entries already in the snapshot (crash between saving the snapshot and emptying the log) are skipped.
- **Two snapshot files, one log:** the index and the texts are saved separately, so a crash can leave one newer than the other. On replay each catches up on its own, applying only the log entries it doesn't have yet.

Verified by adding a vector, killing the server with `kill -9`, and restarting: the vector was recovered. Automated tests simulate each crash case (see Testing).

## Deployment

The whole app ships as **one Docker image** built in three stages:

1. **Node** builds the React UI into static files.
2. **JDK + Gradle** builds the Spring Boot jar with the UI inside it, so one server serves both the page and the API from one address (no CORS).
3. **JRE runtime** with the jar and the embedding model, running as a non-root user, with `data/` on a Docker volume so collections survive container restarts and redeploys.

Notes:
- **Cross-platform builds:** the image is built on an Apple Silicon (Arm) Mac for an x86 server. The two build stages use `--platform=$BUILDPLATFORM` and run natively, since their output (static files, a jar) is chip-independent; only the runtime stage is built for `linux/amd64`. The image is shipped with `docker save | gzip | ssh … docker load`, so the small server never has to build it.
- **Not Alpine:** ONNX Runtime and the tokenizer ship native code built for glibc, so the runtime uses Ubuntu-based Temurin images.
- **Server:** AWS EC2 t3.micro (2 vCPU, 1 GiB) in Sydney, Ubuntu 24.04, with an Elastic IP. Java's heap is capped at 384 MB so Java plus the model fit in 1 GiB, with 2 GB of swap as a safety net. `--restart unless-stopped` brings Hopper back after crashes or reboots.
- **Security:** SSH is open only to my IP; HTTP is public. Writes need the API key, which lives in a `chmod 600` env file on the server and is passed with `--env-file`, so it's never in the code, the image or shell history.

## Engineering notes

**Clustered data needs heuristic neighbour selection.** The first version linked each new vector to its `m` closest neighbours. It scored well on random data but underperformed on SIFT. SIFT is clustered, so a node's closest neighbours all sit in the same cluster, clusters become poorly connected, and searches get stuck in the wrong region. Implementing the paper's heuristic (Algorithm 4), which keeps a candidate only if it's closer to the new vector than to any neighbour already chosen, spreads links out and fixed recall (99.8% recall@10 on siftsmall at ef=100).

**Removing allocation from the hot path.** Targeted changes, measured on 50k clustered 128-d vectors:
- distances read straight from the flat vector array instead of copying each vector out first
- a generation-stamped `int[]` "visited" set instead of a new `HashSet<Integer>` per search
- neighbour lists iterated in place instead of copied

| | Before | After |
|---|---|---|
| Build (50k vectors) | 22.4 s | 14.3 s (**36% faster**) |
| Search at ef=100 | ~4,840 queries/s | ~7,870 queries/s (**63% faster**) |

Recall was unchanged, and all tests still pass.

## What's built

- **`HnswIndex`**: the Hierarchical Navigable Small World index, implementing all four algorithms from the paper:
  - **SEARCH-LAYER**: greedy best-first search on one layer. It uses a **min-heap** of candidates to explore, a bounded **max-heap** of the best `ef` results found so far, and a visited set, and stops early when the closest unexplored candidate is worse than the worst result.
  - **K-NN-SEARCH**: greedy hops (`ef = 1`) down the sparse upper layers, then a careful search on layer 0.
  - **INSERT**: assigns each vector a random top layer (exponentially fewer nodes per layer), finds its neighbours on each layer it lives on, and links them in both directions. A neighbour that goes over its link limit is pruned back.
  - **SELECT-NEIGHBOURS**: the heuristic described above.
  - Links are stored in fixed-capacity `int[]` arrays per layer (`m` on upper layers, `2m` on layer 0). A seeded RNG makes graph builds reproducible.
  - **Persistence:** `save(path)` / `load(path)` with crash-safe writes and validated reads (see above).
- **`server` package** (Spring Boot):
  - **`CollectionController`**: the REST endpoints. **`HealthController`**: `GET /health`.
  - **`CollectionManager`**: all collections by name; loads them on startup and snapshots them on shutdown.
  - **`Collection`**: one named, thread-safe HNSW index with its snapshot file and write-ahead log.
  - **`WriteAheadLog`**: append-only, `fsync`ed log of added vectors and their texts.
  - **`TextStore`**: saves and loads the text attached to each vector id.
  - **`DocumentController`**: text endpoints (`/documents`, `/query`). **`EmbeddingService`**: shares one lazily loaded embedding model.
  - **`WriteGuard`**: API-key check for writes on public servers.
  - **`ApiExceptionHandler`**: maps exceptions to `400` / `404` / `409` / `503` JSON errors.
- **`embedding.Embedder`**: text → 384-number unit vector with all-MiniLM-L6-v2 (tokenize, run the ONNX model, mean-pool, normalise).
- **`demo.LoadNews`**: loads the AG News demo set through the REST API in batches of 64 (CSV parsing, dataset clean-up, JSON escaping).
- **`frontend/`**: React + TypeScript (Vite) search page with example queries, an `ef` slider and similarity scores.
- **`Distance`**: squared Euclidean (L2) distance, including no-copy versions that read directly from the flat storage array.
- **`FlatVectors`**: stores all vectors in **one contiguous `float[]`** (vector `id` starts at `id × dimension`). It grows by doubling. A primitive array avoids per-number object overhead and keeps data cache-friendly.
- **`BruteForceIndex`**: exact k-nearest-neighbour search with a max-heap (O(n log k)). It is the correctness reference ("answer key") for HNSW, and the speed baseline.
- **`SiftBenchmark`**: benchmark runner reporting build time, memory, brute-force baseline, and recall@10, queries/sec and p50/p99 latency per `ef`.
- **`VecsReader`**: loads `.fvecs` / `.ivecs` benchmark files (little-endian binary).
- **`Recall`**: recall@k, the fraction of the true top-k neighbours a search returns.
- **`SearchResult`**: `(id, distance)` record returned by searches.
- **`benchmarks/faiss_baseline.py`**: runs FAISS `IndexHNSWFlat` with identical settings, for comparison.

## Testing

78 JUnit 5 tests (tests that need the SIFT data or the embedding model skip automatically when those files aren't present, e.g. in CI), including:

- **Brute force vs official ground truth:** returns exactly the official top-10 neighbours for all 100 siftsmall queries.
- **SEARCH-LAYER on hand-built graphs:** a chain graph traced by hand, and a fully connected graph where the result must equal brute force exactly.
- **HNSW vs brute force on random data:** recall@10 ≥ 95%, and a larger `ef` must never give lower recall.
- **HNSW on siftsmall:** recall@10 ≥ 95% at `ef = 100` (measured: 99.8%).
- **Persistence:** save → load gives an identical graph and identical search results; adding after a load matches never having saved; truncated, foreign and corrupted files are rejected.
- **REST API:** starts the real server on a random port with a temporary data folder, and checks create → add → search end to end, plus `404`, `409`, `400` (wrong dimension, `k = 0`, missing vector, unsafe name) and that a rejected batch adds nothing.
- **Write-ahead log:** simulated crashes recover every vector with identical search results; a half-written entry is ignored; a crash mid-save doesn't add vectors twice; texts (including non-English characters) come back, and catch up if the crash hit between the two snapshot files.
- **Embeddings:** vectors are 384 numbers of length 1, deterministic, and similar meanings are clearly closer than unrelated ones; end to end, "homemade loaf recipe" finds "How to bake sourdough bread at home" with no shared words.
- **Write protection:** a server started with a key rejects writes with no key or a wrong key (`401`), accepts them with the right key, and keeps reads and searches open.
- **Bug-injection check:** removing the reverse link in INSERT drops recall to 0% and fails 4 tests, which confirms the tests catch real graph bugs.

## Design decisions

- **Java 21+**, no external runtime dependencies in the engine; Spring Boot only in the server layer.
- **`float` (32-bit)**: matches the dataset and typical embedding models, and uses half the memory of `double`.
- **Squared L2 distance**: same ranking as L2, and cheaper to compute.
- **Flat primitive storage**: one allocation, fewer objects for the garbage collector, sequential memory access.
- **Fixed-capacity link arrays**: HNSW caps links per node, so each node's neighbour lists are plain `int[]` arrays that never need to grow.
- **Heuristic neighbour selection**: needed for good recall on clustered, real-world data.
- **Local embeddings**: a small model (22M parameters, 90 MB) running in-process keeps the demo free, private and independent of external APIs.

## Project structure

```
src/main/java/com/hopper/
  HnswIndex.java         HNSW index: search-layer, insert, k-NN search, neighbour selection
  Distance.java          squared L2 distance (plus no-copy versions)
  FlatVectors.java       contiguous vector storage
  SearchResult.java      (id, distance) result
  BruteForceIndex.java   exact k-NN search (reference implementation)
  VecsReader.java        .fvecs / .ivecs dataset reader
  Recall.java            recall@k evaluation
  SiftBenchmark.java     benchmark runner
  server/
    HopperServerApplication.java   Spring Boot entry point
    CollectionController.java      REST endpoints
    HealthController.java          GET /health
    CollectionManager.java         collections by name, load on startup, save on shutdown
    Collection.java                thread-safe named index + snapshot + write-ahead log
    WriteAheadLog.java             append-only fsynced log
    CollectionInfo.java            JSON summary of a collection
    DocumentController.java        text endpoints: /documents, /query
    EmbeddingService.java          shared, lazily loaded embedding model
    TextStore.java                 text for each vector id
    Hit.java                       search result with text
    WriteGuard.java, WebConfig.java   API key for writes
    ApiExceptionHandler.java       exceptions → 400/404/409/503
  embedding/
    Embedder.java                  text → 384-d unit vector (all-MiniLM-L6-v2 via ONNX Runtime)
  demo/
    LoadNews.java                  loads the AG News demo set through the API
src/test/java/com/hopper/
  …                      JUnit 5 tests for every class
  server/HopperApiTest.java        end-to-end REST API tests
benchmarks/
  faiss_baseline.py      FAISS comparison script
  plot_results.py        draws the recall-vs-speed chart from results/
frontend/                React + TypeScript search UI (Vite)
docs/
  recall-vs-qps-sift.png
  demo.png
Dockerfile               3-stage build: React → jar → runtime with the model
```

## Getting started

**Requirements:** Java 21+ (the Gradle wrapper downloads Gradle automatically). Docker for the demo image; Node.js to work on the UI.

```bash
git clone https://github.com/Sun-Hongyi/Hopper.git
cd Hopper
./gradlew test
```

### Run the semantic-search demo with Docker

```bash
docker build -t hopper .
docker run -d --name hopper -p 8080:8080 -v hopper-data:/app/data hopper

mkdir -p data
curl -L -o data/ag_news_test.csv https://raw.githubusercontent.com/mhjabreel/CharCnn_Keras/master/data/ag_news_csv/test.csv
./gradlew loadDemo        # embeds and loads 7,600 articles (about a minute)
```

Open http://localhost:8080. On a server with `HOPPER_WRITE_TOKEN` set, export the same variable before `loadDemo`.

### Run without Docker

```bash
mkdir -p models/all-MiniLM-L6-v2
curl -L -o models/all-MiniLM-L6-v2/model.onnx https://huggingface.co/sentence-transformers/all-MiniLM-L6-v2/resolve/main/onnx/model.onnx
curl -L -o models/all-MiniLM-L6-v2/tokenizer.json https://huggingface.co/sentence-transformers/all-MiniLM-L6-v2/resolve/main/tokenizer.json
./gradlew bootRun                         # API on localhost:8080
cd frontend && npm install && npm run dev # UI on localhost:5173 (in a second terminal)
```

### Datasets

Datasets are git-ignored. Tests that use SIFT are skipped automatically if the data isn't present.

```bash
mkdir -p data && cd data
curl -O ftp://ftp.irisa.fr/local/texmex/corpus/siftsmall.tar.gz   # 10k vectors, a few MB
curl -O ftp://ftp.irisa.fr/local/texmex/corpus/sift.tar.gz        # SIFT1M, ~160 MB
tar -xzf siftsmall.tar.gz && tar -xzf sift.tar.gz
cd ..
```

SIFT comes from the [Texmex corpus](http://corpus-texmex.irisa.fr/).

### Benchmarks

```bash
./gradlew benchmark -Pdataset=data/siftsmall          # seconds
./gradlew benchmark -Pdataset=data/sift               # first run ~8 min (builds and saves the index); later runs load it in seconds
./gradlew benchmark -Pdataset=data/sift -Pm=32 -PefConstruction=400   # other settings
```

FAISS comparison:

```bash
python3 -m venv .venv && source .venv/bin/activate
pip install faiss-cpu numpy
python benchmarks/faiss_baseline.py data/sift
```

The built index is saved to `data/<dataset>-m16-efc200.hnsw` and reused on later runs (delete it to force a rebuild). Results are printed as tables and saved as CSV files in `results/`. To redraw the chart from them:

```bash
pip install matplotlib
python benchmarks/plot_results.py
```

## Roadmap

- [x] Distance, storage, brute-force search, dataset loader, recall
- [x] HNSW index, target recall@10 ≥ 95% on siftsmall (achieved 99.8%)
- [x] SIFT1M benchmarks: build time, QPS, p50/p99 latency, memory, recall-vs-speed
- [x] Comparison with FAISS on the same machine
- [x] Performance: no-copy distance reads, primitive visited set
- [ ] SIMD distance with Java's Vector API; primitive heaps
- [ ] Multi-threaded index construction
- [x] Persistence: save/load snapshots (crash-safe writes, validated reads)
- [x] REST API with named collections, error handling and per-collection locking
- [x] Write-ahead log for crash recovery
- [ ] Metadata (payloads) and filtered search
- [ ] Read/write locks so searches on the same collection can run in parallel
- [x] Local text embeddings (all-MiniLM-L6-v2) and text stored with each vector
- [x] React search UI, Docker image, deployed on AWS EC2 with API-key-protected writes
- [ ] Delete endpoint for collections
- [ ] Show recall against exact search next to each query in the UI
- [ ] HTTPS with a domain name

## References

- Malkov & Yashunin, *Efficient and robust approximate nearest neighbor search using Hierarchical Navigable Small World graphs* ([arXiv:1603.09320](https://arxiv.org/abs/1603.09320))
- Jégou et al., Texmex SIFT datasets
- [FAISS](https://github.com/facebookresearch/faiss), used for comparison only
- [all-MiniLM-L6-v2](https://huggingface.co/sentence-transformers/all-MiniLM-L6-v2) sentence-embedding model (Sentence Transformers)
- AG News dataset (Zhang, Zhao & LeCun, *Character-level Convolutional Networks for Text Classification*, 2015)
