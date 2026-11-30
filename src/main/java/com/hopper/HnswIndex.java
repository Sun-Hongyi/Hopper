package com.hopper;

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
        if (m < 2 || efConstruction < 1) {
            throw new IllegalArgumentException("need m >= 2 and efConstruction >= 1");
        }
        this.vectors = new FlatVectors(dimension, initialCapacity);
        this.m = m;
        this.maxM0 = 2 * m;
        this.efConstruction = efConstruction;
        this.levelMultiplier = 1.0 / Math.log(m);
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
