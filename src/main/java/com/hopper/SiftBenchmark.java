package com.hopper;

import java.io.IOException;
import java.io.PrintWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;

// Benchmarks HnswIndex on a SIFT-format dataset (siftsmall or sift = SIFT1M).
//
// Usage (via Gradle):  ./gradlew benchmark -Pdataset=data/siftsmall
//                      ./gradlew benchmark -Pdataset=data/sift
// Optional:            -Pm=16 -PefConstruction=200
//
// Reports: build time, memory, brute-force baseline, and for each ef: recall@10, queries/sec, p50/p99 latency.
// Also writes the table to results/<dataset>-m<M>-efc<EFC>.csv
//
// The built index is saved to data/<dataset>-m<M>-efc<EFC>.hnsw. Later runs load it instead of
// rebuilding (delete the file to force a rebuild).
public final class SiftBenchmark {

    private static final int K = 10;
    private static final int[] EF_VALUES = {10, 20, 40, 80, 120, 200, 400};
    private static final int BRUTE_FORCE_QUERIES = 100; // brute force is slow on 1M vectors, so time a sample

    public static void main(String[] args) throws IOException {
        Path dir = Path.of(args.length > 0 ? args[0] : "data/siftsmall");
        int m = args.length > 1 ? Integer.parseInt(args[1]) : 16;
        int efConstruction = args.length > 2 ? Integer.parseInt(args[2]) : 200;
        String name = dir.getFileName().toString(); // "siftsmall" or "sift"

        // ── load ──
        System.out.println("Loading " + dir + " ...");
        float[][] base = VecsReader.readFvecs(dir.resolve(name + "_base.fvecs"));
        float[][] queries = VecsReader.readFvecs(dir.resolve(name + "_query.fvecs"));
        int[][] truth = VecsReader.readIvecs(dir.resolve(name + "_groundtruth.ivecs"));
        int dim = base[0].length;
        System.out.printf("%,d base vectors, %,d queries, dimension %d%n", base.length, queries.length, dim);
        System.out.printf("Settings: m = %d, efConstruction = %d, k = %d%n%n", m, efConstruction, K);

        // ── build (or load a previously saved index) ──
        Path indexFile = Path.of("data", name + "-m" + m + "-efc" + efConstruction + ".hnsw");
        HnswIndex index;
        if (Files.exists(indexFile)) {
            long start = System.nanoTime();
            index = HnswIndex.load(indexFile);
            System.out.printf("Loaded saved index from %s in %.1f s (delete it to rebuild)%n%n",
                    indexFile, (System.nanoTime() - start) / 1e9);
        } else {
            long memBefore = usedMemory();
            HnswIndex built = new HnswIndex(dim, m, efConstruction, 42, base.length);
            long start = System.nanoTime();
            for (int i = 0; i < base.length; i++) {
                built.add(base[i]);
                if ((i + 1) % 100_000 == 0) {
                    System.out.printf("  built %,d / %,d (%.0f s)%n", i + 1, base.length, (System.nanoTime() - start) / 1e9);
                }
            }
            double buildSeconds = (System.nanoTime() - start) / 1e9;
            long indexBytes = usedMemory() - memBefore;
            System.out.printf("Build: %.1f s (%,.0f vectors/s)%n", buildSeconds, base.length / buildSeconds);
            System.out.printf("Index memory (vectors + graph): ~%,d MB%n", indexBytes / (1024 * 1024));

            // save, then load it straight back and benchmark the LOADED copy (proves the file works)
            start = System.nanoTime();
            built.save(indexFile);
            double saveSeconds = (System.nanoTime() - start) / 1e9;
            built = null;
            start = System.nanoTime();
            index = HnswIndex.load(indexFile);
            double loadSeconds = (System.nanoTime() - start) / 1e9;
            System.out.printf("Saved to %s (%,d MB) in %.1f s; loaded back in %.1f s (%.0fx faster than rebuilding)%n%n",
                    indexFile, Files.size(indexFile) / (1024 * 1024), saveSeconds, loadSeconds, buildSeconds / loadSeconds);
        }

        // ── brute-force baseline (exact search, 100% recall) ──
        int bfCount = Math.min(BRUTE_FORCE_QUERIES, queries.length);
        long start = System.nanoTime();
        for (int q = 0; q < bfCount; q++) {
            bruteForceTopK(base, queries[q], K);
        }
        double bfQps = bfCount / ((System.nanoTime() - start) / 1e9);
        System.out.printf("Brute force: %,.1f queries/s (exact, measured on %d queries)%n%n", bfQps, bfCount);

        // ── HNSW at each ef ──
        StringBuilder csv = new StringBuilder("ef,recall_at_10,qps,p50_ms,p99_ms,speedup_vs_brute_force\n");
        System.out.println("| ef | Recall@10 | Queries/s | p50 (ms) | p99 (ms) | vs brute force |");
        System.out.println("|---|---|---|---|---|---|");
        long[] latencies = new long[queries.length];

        for (int ef : EF_VALUES) {
            // warm-up: let the JIT compile the hot code before timing
            for (int w = 0; w < 2; w++) {
                for (float[] q : queries) {
                    index.search(q, K, ef);
                }
            }

            double recallSum = 0;
            long total = System.nanoTime();
            for (int q = 0; q < queries.length; q++) {
                long t = System.nanoTime();
                List<SearchResult> results = index.search(queries[q], K, ef);
                latencies[q] = System.nanoTime() - t;
                recallSum += Recall.atK(results, truth[q], K);
            }
            double seconds = (System.nanoTime() - total) / 1e9;

            double recall = recallSum / queries.length;
            double qps = queries.length / seconds;
            long[] sorted = latencies.clone();
            Arrays.sort(sorted);
            double p50 = percentile(sorted, 50) / 1e6;
            double p99 = percentile(sorted, 99) / 1e6;
            double speedup = qps / bfQps;

            System.out.printf("| %d | %.2f%% | %,.0f | %.3f | %.3f | %,.0fx |%n", ef, recall * 100, qps, p50, p99, speedup);
            csv.append(String.format("%d,%.4f,%.1f,%.4f,%.4f,%.1f%n", ef, recall, qps, p50, p99, speedup));
        }

        Path out = Path.of("results", name + "-m" + m + "-efc" + efConstruction + ".csv");
        Files.createDirectories(out.getParent());
        try (PrintWriter w = new PrintWriter(Files.newBufferedWriter(out))) {
            w.print(csv);
        }
        System.out.println("\nSaved " + out);
    }

    // exact top-k by checking every vector (same idea as BruteForceIndex, without copying the data again)
    private static int[] bruteForceTopK(float[][] base, float[] query, int k) {
        java.util.PriorityQueue<SearchResult> heap =
                new java.util.PriorityQueue<>((a, b) -> Float.compare(b.distance(), a.distance()));
        for (int i = 0; i < base.length; i++) {
            float d = Distance.l2Squared(query, base[i]);
            if (heap.size() < k) {
                heap.add(new SearchResult(i, d));
            } else if (d < heap.peek().distance()) {
                heap.poll();
                heap.add(new SearchResult(i, d));
            }
        }
        return heap.stream().mapToInt(SearchResult::id).toArray();
    }

    private static long percentile(long[] sorted, int p) {
        int i = (int) Math.ceil(p / 100.0 * sorted.length) - 1;
        return sorted[Math.max(0, Math.min(i, sorted.length - 1))];
    }

    private static long usedMemory() {
        Runtime rt = Runtime.getRuntime();
        for (int i = 0; i < 3; i++) {
            System.gc();
        }
        return rt.totalMemory() - rt.freeMemory();
    }
}
