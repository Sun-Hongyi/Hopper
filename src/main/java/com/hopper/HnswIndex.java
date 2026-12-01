package com.hopper;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.FloatBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.PriorityQueue;
import java.util.Random;

public class HnswIndex {
    private final FlatVectors vectors; //the vectors themselves
    private final int m; //max links per node on layers 1 and up
    private final int maxM0; //max links per node on layer 0 (2 * m)
    private final int efConstruction; //candidates tracked while inserting
    private final double levelMultiplier; //controls how quickly upper layers thin out: 1 / ln(m)
    private final Random random; //decides each new node's top layer
    private final long seed; //kept so a loaded index can replay the RNG and continue exactly where it left off

    //index file format: "HNSW" magic number + version, so we can reject wrong or future files
    private static final int MAGIC = 0x484E5357;
    private static final int FORMAT_VERSION = 1;

    private final List<Node> nodes = new ArrayList<>(); //nodes.get(id) = that vector's links
    private int entryPoint = -1; //id where every search starts (-1 = empty)
    private int maxLevel = -1; //highest layer in the graph

    //"visited" marks for searchLayer: visitedMark[id] == visitGeneration means "visited in this search".
    //Bumping the generation clears every mark at once, so no HashSet and no clearing loop per search.
    private int[] visitedMark = new int[1024];
    private int visitGeneration = 0;

    //constructor: fixed seed, so the same inserts always build the same graph
    public HnswIndex(int dimension, int m, int efConstruction) {
        this(dimension, m, efConstruction, 42);
    }

    //constructor with a chosen random seed
    public HnswIndex(int dimension, int m, int efConstruction, long seed) {
        this(dimension, m, efConstruction, seed, 1024);
    }

    //constructor with a seed and the expected number of vectors (avoids grow-and-copy when loading big datasets)
    public HnswIndex(int dimension, int m, int efConstruction, long seed, int initialCapacity) {
        this(new FlatVectors(dimension, initialCapacity), m, efConstruction, seed);
    }

    //shared by the public constructors and by load(): takes ready-made storage
    private HnswIndex(FlatVectors vectors, int m, int efConstruction, long seed) {
        if (m < 2 || efConstruction < 1) {
            throw new IllegalArgumentException("need m >= 2 and efConstruction >= 1");
        }
        this.vectors = vectors;
        this.m = m;
        this.maxM0 = 2 * m;
        this.efConstruction = efConstruction;
        this.levelMultiplier = 1.0 / Math.log(m);
        this.seed = seed;
        this.random = new Random(seed);
    }

    //one vector's place in the graph
    private static final class Node {
        final int level; //highest layer this node appears on
        final int[][] links; //links[layer] = neighbour ids (fixed capacity)
        final int[] linkCount; //how many slots of links[layer] are used

        Node(int level, int m, int maxM0) {
            this.level = level;
            this.links = new int[level + 1][];
            this.linkCount = new int[level + 1];
            for (int layer = 0; layer <= level; layer++) {
                links[layer] = new int[layer == 0 ? maxM0 : m];
            }
        }

        void addLink(int layer, int neighbour) {
            if (linkCount[layer] == links[layer].length) {
                throw new IllegalStateException("node is full on layer " + layer);
            }
            links[layer][linkCount[layer]++] = neighbour;
        }
    }

    // ── public API ────────────────────────────────────────────────────

    // INSERT: store the vector and link it into the graph; returns its id
    public int add(float[] vector) {
        //remember the graph's entry point and height BEFORE this node changes them
        int oldEntry = entryPoint;
        int oldMaxLevel = maxLevel;

        int level = randomLevel();
        int id = addNode(vector, level); //stores it; becomes the entry point if it's the new tallest

        if (oldEntry == -1) {
            return id; //first vector: nothing to link to yet
        }

        //1. layers above the new node's level: quick greedy hops (ef = 1) to get close
        int ep = oldEntry;
        for (int layer = oldMaxLevel; layer > level; layer--) {
            ep = searchLayer(vector, ep, 1, layer).get(0).id();
        }

        //2. layers the new node lives on: careful search, then link to the best m
        for (int layer = Math.min(level, oldMaxLevel); layer >= 0; layer--) {
            List<SearchResult> candidates = searchLayer(vector, ep, efConstruction, layer);
            List<Integer> chosen = selectNeighbours(candidates, m);
            for (int n : chosen) {
                nodes.get(id).addLink(layer, n); //new node → neighbour (never more than m, so never full)
                linkWithPruning(n, id, layer); //neighbour → new node (may need trimming)
            }
            ep = candidates.get(0).id(); //closest found becomes the start for the next layer down
        }
        return id;
    }

    // K-NN-SEARCH: the k closest vectors to the query; bigger ef = more accurate, slower
    public List<SearchResult> search(float[] query, int k, int ef) {
        if (query.length != vectors.getDimension()) {
            throw new IllegalArgumentException("expected dimension " + vectors.getDimension() + " but got " + query.length);
        }
        if (k <= 0) {
            throw new IllegalArgumentException("k must be positive: " + k);
        }
        if (entryPoint == -1) {
            return new ArrayList<>(); //empty index
        }

        //upper layers: greedy hops toward the query
        int ep = entryPoint;
        for (int layer = maxLevel; layer > 0; layer--) {
            ep = searchLayer(query, ep, 1, layer).get(0).id();
        }

        //layer 0: careful search keeping at least k candidates, then return the best k
        List<SearchResult> results = searchLayer(query, ep, Math.max(ef, k), 0);
        return new ArrayList<>(results.subList(0, Math.min(k, results.size())));
    }

    public int getSize() {
        return vectors.getSize();
    }

    public int getDimension() {
        return vectors.getDimension();
    }

    // ── persistence ──────────────────────────────────────────────────

    // Saves the whole index (settings, vectors, graph) to one binary file.
    // Writes to a temporary file first and then renames it, so a crash mid-save
    // never leaves a half-written index behind: you get the old file or the new one.
    //
    // Layout: magic, version, dimension, m, efConstruction, seed, size, entryPoint, maxLevel,
    //         size * dimension floats, then per node: level, and per layer: linkCount + link ids
    public void save(Path path) throws IOException {
        Path tmp = path.resolveSibling(path.getFileName() + ".tmp");
        int dim = vectors.getDimension();
        int size = vectors.getSize();
        try (DataOutputStream out = new DataOutputStream(
                new BufferedOutputStream(Files.newOutputStream(tmp), 1 << 20))) {
            out.writeInt(MAGIC);
            out.writeInt(FORMAT_VERSION);
            out.writeInt(dim);
            out.writeInt(m);
            out.writeInt(efConstruction);
            out.writeLong(seed);
            out.writeInt(size);
            out.writeInt(entryPoint);
            out.writeInt(maxLevel);

            writeFloats(out, vectors.rawData(), size * dim);

            for (Node node : nodes) {
                out.writeInt(node.level);
                for (int layer = 0; layer <= node.level; layer++) {
                    out.writeInt(node.linkCount[layer]);
                    for (int i = 0; i < node.linkCount[layer]; i++) {
                        out.writeInt(node.links[layer][i]);
                    }
                }
            }
        }
        Files.move(tmp, path, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
    }

    // Loads an index written by save(). Checks every field, so a corrupted or
    // wrong file fails with a clear IOException instead of a broken graph.
    // After loading, add() continues exactly as if the index had never been saved.
    public static HnswIndex load(Path path) throws IOException {
        try (DataInputStream in = new DataInputStream(
                new BufferedInputStream(Files.newInputStream(path), 1 << 20))) {
            if (in.readInt() != MAGIC) {
                throw new IOException("not a Hopper index file: " + path);
            }
            int version = in.readInt();
            if (version != FORMAT_VERSION) {
                throw new IOException("unsupported index format version " + version + " in " + path);
            }
            int dim = in.readInt();
            int m = in.readInt();
            int efConstruction = in.readInt();
            long seed = in.readLong();
            int size = in.readInt();
            int entryPoint = in.readInt();
            int maxLevel = in.readInt();

            check(dim > 0 && m >= 2 && efConstruction >= 1 && size >= 0, "bad header", path);
            if (size == 0) {
                check(entryPoint == -1 && maxLevel == -1, "empty index with an entry point", path);
            } else {
                check(entryPoint >= 0 && entryPoint < size && maxLevel >= 0, "bad entry point", path);
            }

            float[] data = readFloats(in, Math.multiplyExact(size, dim));
            HnswIndex index = new HnswIndex(FlatVectors.fromRaw(dim, data, size), m, efConstruction, seed);

            for (int id = 0; id < size; id++) {
                int level = in.readInt();
                check(level >= 0 && level <= maxLevel, "bad level for node " + id, path);
                Node node = new Node(level, index.m, index.maxM0);
                for (int layer = 0; layer <= level; layer++) {
                    int count = in.readInt();
                    check(count >= 0 && count <= node.links[layer].length, "bad link count for node " + id, path);
                    for (int i = 0; i < count; i++) {
                        int neighbour = in.readInt();
                        check(neighbour >= 0 && neighbour < size, "bad link from node " + id, path);
                        node.links[layer][i] = neighbour;
                    }
                    node.linkCount[layer] = count;
                }
                index.nodes.add(node);
            }
            if (size > 0) {
                check(index.nodes.get(entryPoint).level == maxLevel, "entry point is not on the top layer", path);
            }
            check(in.read() == -1, "unexpected data at end of file", path);

            index.entryPoint = entryPoint;
            index.maxLevel = maxLevel;
            //replay the random generator: every add() drew exactly one random level
            for (int i = 0; i < size; i++) {
                index.random.nextDouble();
            }
            return index;
        }
    }

    private static void check(boolean ok, String problem, Path path) throws IOException {
        if (!ok) {
            throw new IOException("corrupt index file (" + problem + "): " + path);
        }
    }

    //write floats in 1 MB chunks (much faster than one writeFloat call per number)
    private static void writeFloats(DataOutputStream out, float[] data, int count) throws IOException {
        ByteBuffer buffer = ByteBuffer.allocate(1 << 20);
        FloatBuffer floats = buffer.asFloatBuffer();
        for (int offset = 0; offset < count; ) {
            int n = Math.min(count - offset, floats.capacity());
            floats.clear();
            floats.put(data, offset, n);
            out.write(buffer.array(), 0, n * Float.BYTES);
            offset += n;
        }
    }

    //read floats back in 1 MB chunks
    private static float[] readFloats(DataInputStream in, int count) throws IOException {
        float[] data = new float[count];
        byte[] bytes = new byte[1 << 20];
        FloatBuffer floats = ByteBuffer.wrap(bytes).asFloatBuffer();
        for (int offset = 0; offset < count; ) {
            int n = Math.min(count - offset, bytes.length / Float.BYTES);
            in.readFully(bytes, 0, n * Float.BYTES);
            floats.clear();
            floats.get(data, offset, n);
            offset += n;
        }
        return data;
    }

    // ── internal helpers ─────────────────────────────────────────────

    //random top layer: most nodes get 0, about 1 in m get 1+, about 1 in m^2 get 2+, ...
    private int randomLevel() {
        double r = 1.0 - random.nextDouble(); //in (0, 1], so log never sees 0
        return (int) Math.floor(-Math.log(r) * levelMultiplier);
    }

    //SELECT-NEIGHBOURS (heuristic, paper Algorithm 4): go through candidates closest first and keep one
    //only if it is closer to the base node than to every neighbour already kept.
    //This spreads links out in different directions instead of all into one tight cluster,
    //which keeps clustered data (like SIFT) well connected.
    //`candidates` must be sorted closest first, with distances measured from the base node.
    private List<Integer> selectNeighbours(List<SearchResult> candidates, int max) {
        List<Integer> chosen = new ArrayList<>();
        for (SearchResult c : candidates) {
            if (chosen.size() >= max) {
                break;
            }
            boolean keep = true;
            for (int s : chosen) {
                if (distanceBetween(c.id(), s) < c.distance()) {
                    keep = false; //an already-chosen neighbour is closer to it: it's "covered"
                    break;
                }
            }
            if (keep) {
                chosen.add(c.id());
            }
        }
        return chosen;
    }

    //add a link from `from` to `to`; if `from` is already full on this layer,
    //keep only its closest neighbours (old ones + the new one)
    private void linkWithPruning(int from, int to, int layer) {
        Node node = nodes.get(from);
        int capacity = node.links[layer].length;
        if (node.linkCount[layer] < capacity) {
            node.addLink(layer, to);
            return;
        }

        List<SearchResult> all = new ArrayList<>();
        for (int i = 0; i < node.linkCount[layer]; i++) {
            int n = node.links[layer][i];
            all.add(new SearchResult(n, distanceBetween(from, n)));
        }
        all.add(new SearchResult(to, distanceBetween(from, to)));
        all.sort((a, b) -> Float.compare(a.distance(), b.distance()));

        List<Integer> keep = selectNeighbours(all, capacity);
        node.linkCount[layer] = 0;
        for (int n : keep) {
            node.links[layer][node.linkCount[layer]++] = n;
        }
    }

    //distance from a query to stored vector `id`, read straight from the flat array (no copy)
    private float distanceTo(float[] query, int id) {
        return Distance.l2Squared(query, vectors.rawData(), id * vectors.getDimension());
    }

    //distance between two stored vectors (no copies)
    private float distanceBetween(int a, int b) {
        int dim = vectors.getDimension();
        return Distance.l2Squared(vectors.rawData(), a * dim, b * dim, dim);
    }

    //building blocks

    //store a vector as a node on layers 0..level, returns the id
    int addNode(float[] vector, int level) {
        int id = vectors.add(vector);
        nodes.add(new Node(level, m, maxM0));
        if (level > maxLevel) {
            maxLevel = level;
            entryPoint = id;
        }
        return id;
    }

    // link a and b to each other on one layer
    void connect(int a, int b, int layer) {
        nodes.get(a).addLink(layer, b);
        nodes.get(b).addLink(layer, a);
    }

    // the neighbour ids of a node on one layer
    int[] neighbours(int id, int layer) {
        Node node = nodes.get(id);
        return Arrays.copyOf(node.links[layer], node.linkCount[layer]);
    }

    //highest layer in the graph (-1 if empty); for tests
    int getMaxLevel() {
        return maxLevel;
    }

    // SEARCH-LAYER: explore one layer starting from `start`;
    // return the ef closest nodes found, closest first
    List<SearchResult> searchLayer(float[] query, int start, int ef, int layer) {
        // 1. set up: start a fresh "visited" generation (instead of a new HashSet)
        if (visitedMark.length < vectors.getSize()) {
            visitedMark = Arrays.copyOf(visitedMark, Math.max(vectors.getSize(), visitedMark.length * 2));
        }
        if (visitGeneration == Integer.MAX_VALUE) { //practically never: reset after ~2 billion searches
            Arrays.fill(visitedMark, 0);
            visitGeneration = 0;
        }
        int generation = ++visitGeneration;

        // candidates: MIN-heap, closest on top (what to explore next)
        PriorityQueue<SearchResult> candidates =
                new PriorityQueue<>((a, b) -> Float.compare(a.distance(), b.distance()));

        // results: MAX-heap, furthest on top (best ef found so far; worst easy to drop)
        PriorityQueue<SearchResult> results =
                new PriorityQueue<>((a, b) -> Float.compare(b.distance(), a.distance()));

        SearchResult first = new SearchResult(start, distanceTo(query, start));
        visitedMark[start] = generation;
        candidates.add(first);
        results.add(first);

        // 2. best-first search
        while (!candidates.isEmpty()) {
            SearchResult c = candidates.poll();                 // closest unexplored node

            // if even the closest unexplored node is worse than our worst result,
            // nothing left can improve the results: stop
            if (c.distance() > results.peek().distance()) {
                break;
            }

            Node node = nodes.get(c.id());
            int[] links = node.links[layer];
            int count = node.linkCount[layer];
            for (int i = 0; i < count; i++) {                    // read links directly (no copy)
                int n = links[i];
                if (visitedMark[n] == generation) {
                    continue;                                    // already checked
                }
                visitedMark[n] = generation;

                float d = distanceTo(query, n);
                if (results.size() < ef || d < results.peek().distance()) {
                    SearchResult r = new SearchResult(n, d);
                    candidates.add(r);                           // explore it later
                    results.add(r);                              // it's one of the best so far
                    if (results.size() > ef) {
                        results.poll();                          // keep only the best ef
                    }
                }
            }
        }

        // 3. closest first
        List<SearchResult> sorted = new ArrayList<>(results);
        sorted.sort((a, b) -> Float.compare(a.distance(), b.distance()));
        return sorted;
    }
}
