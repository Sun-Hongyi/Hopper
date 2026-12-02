import { useEffect, useState, type FormEvent } from "react";
import "./App.css";

//what the Hopper API returns
type Hit = { id: number; distance: number; text: string | null };
type CollectionInfo = { name: string; dimension: number; size: number };

const EXAMPLES = [
  "rocket launch into space",
  "oil prices going up",
  "football transfer rumours",
  "new smartphone release",
];

//distance is squared L2 between unit vectors, so cosine similarity = 1 - distance / 2
function similarity(distance: number): number {
  return Math.max(0, 1 - distance / 2);
}

export default function App() {
  const [collections, setCollections] = useState<CollectionInfo[]>([]);
  const [collection, setCollection] = useState("news");
  const [query, setQuery] = useState("");
  const [ef, setEf] = useState(50);
  const [hits, setHits] = useState<Hit[]>([]);
  const [millis, setMillis] = useState<number | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [loading, setLoading] = useState(false);

  //on page load: fetch the text collections (dimension 384) for the dropdown
  useEffect(() => {
    fetch("/collections")
      .then((response) => response.json())
      .then((all: CollectionInfo[]) => {
        const textCollections = all.filter((c) => c.dimension === 384);
        setCollections(textCollections);
        if (textCollections.length > 0 && !textCollections.some((c) => c.name === "news")) {
          setCollection(textCollections[0].name);
        }
      })
      .catch(() => setError("Can't reach the Hopper server. Is it running?"));
  }, []);

  async function search(text: string) {
    if (!text.trim()) {
      return;
    }
    setQuery(text);
    setLoading(true);
    setError(null);
    const start = performance.now();
    try {
      const response = await fetch(`/collections/${collection}/query`, {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ text, k: 10, ef }),
      });
      const body = await response.json();
      if (!response.ok) {
        throw new Error(body.error ?? `HTTP ${response.status}`);
      }
      setHits(body.results);
      setMillis(performance.now() - start);
    } catch (e) {
      setError(e instanceof Error ? e.message : String(e));
      setHits([]);
      setMillis(null);
    } finally {
      setLoading(false);
    }
  }

  function onSubmit(event: FormEvent) {
    event.preventDefault(); //stop the browser reloading the page
    search(query);
  }

  const current = collections.find((c) => c.name === collection);

  return (
    <main className="page">
      <header className="header">
        <h1>Hopper</h1>
        <p>Semantic search on a vector database built from scratch in Java</p>
      </header>

      <form className="search" onSubmit={onSubmit}>
        <input
          value={query}
          onChange={(e) => setQuery(e.target.value)}
          placeholder="Search by meaning, e.g. dog behaviour advice"
          autoFocus
        />
        <button type="submit" disabled={loading || !query.trim()}>
          {loading ? "Searching…" : "Search"}
        </button>
      </form>

      <div className="examples">
        <span>Try:</span>
        {EXAMPLES.map((example) => (
          <button key={example} type="button" onClick={() => search(example)}>
            {example}
          </button>
        ))}
      </div>

      <div className="controls">
        <label>
          Collection
          <select value={collection} onChange={(e) => setCollection(e.target.value)}>
            {collections.map((c) => (
              <option key={c.name} value={c.name}>
                {c.name} ({c.size.toLocaleString()} docs)
              </option>
            ))}
          </select>
        </label>
        <label className="ef">
          Accuracy (ef = {ef})
          <input type="range" min={10} max={400} step={10} value={ef}
            onChange={(e) => setEf(Number(e.target.value))} />
          <small>higher explores more of the graph: more accurate, slower</small>
        </label>
      </div>

      {error && <p className="error">{error}</p>}

      {millis !== null && !error && (
        <p className="status">
          {hits.length} results from {current ? current.size.toLocaleString() : "?"} documents
          in {millis.toFixed(0)} ms (including embedding the query)
        </p>
      )}

      <ol className="results">
        {hits.map((hit) => {
          const score = similarity(hit.distance);
          return (
            <li key={hit.id}>
              <div className="score">
                <div className="bar"><div style={{ width: `${score * 100}%` }} /></div>
                <span>{(score * 100).toFixed(0)}% match</span>
              </div>
              <p>{hit.text ?? <em>(no text stored for id {hit.id})</em>}</p>
            </li>
          );
        })}
      </ol>
    </main>
  );
}
