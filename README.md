# Search Typeahead System with Distributed Hashing & Batch Writes

A high-performance search suggestion (typeahead) system built in **Java** using **Spring Boot**, **H2 Database**, and an in-memory **Trie** index. The system serves suggestions under sub-millisecond latencies, uses consistent hashing to route requests across logical cache nodes, handles search spikes using a recency-decay scoring formula, and flushes search counts in aggregated batches to minimize database write pressure.

---

## 1. System Architecture

```mermaid
graph TD
    Client[Web UI Frontend] -->|GET /suggest?q=xxx| SuggestController[Typeahead Controller]
    Client -->|POST /search?q=xxx| SuggestController
    
    SuggestController -->|1. Route Key| CacheRouter[Consistent Hash Router]
    CacheRouter -->|Hash Ring lookup| NodeMap[Cache Ring: 400 Virtual Nodes]
    NodeMap -->|Route to| CacheNode[Cache Node: e.g., CacheNode-2]
    
    CacheNode -->|Cache Hit| SuggestController
    CacheNode -->|Cache Miss| SearchService[Search Service]
    
    SearchService -->|Prefix Query| TrieIndex[In-Memory Trie Index]
    TrieIndex -->|Return matches| SearchService
    SearchService -->|Write to Node Cache| CacheNode
    
    SuggestController -->|POST search| BatchWriter[In-Memory Batch Queue]
    BatchWriter -->|Buffer & Aggregate| AggregateMap[Buffer Map]
    
    Scheduler[Background Scheduler] -->|Every 5s / Threshold| FlushProcess[Flush Thread]
    FlushProcess -->|Batch Merge SQL| Database[(H2 File Database)]
    FlushProcess -->|Update Counts| TrieIndex
    FlushProcess -->|Invalidate prefixes| CacheRouter
```

### Components
1. **Frontend Dashboard**: A premium, glassmorphic dark-theme UI with debounced typeahead lookup, keyboard navigation (up/down arrow selection), and real-time dashboard plotting query latencies, cache hit rate, database reads/writes, and write savings.
2. **REST Controller**: Exposes the core endpoints (`/suggest`, `/search`, `/cache/debug`, `/metrics`, `/trending`).
3. **Consistent Hash Router**: Manages 4 logical cache nodes. It uses an MD5-based 32-bit hash ring with **100 virtual nodes per physical node** to ensure query prefixes are distributed evenly and routed consistently.
4. **Cache Nodes**: Local memory stores that serve prefix suggestion results with a **60-second TTL** to avoid stale data.
5. **In-Memory Trie Index**: Built on startup from database counts. It provides $O(L)$ prefix lookup speeds (where $L$ is the prefix length), bypassing expensive database `LIKE` queries.
6. **Batch Writer**: Buffers user search clicks in a concurrent map, aggregating counts. A background scheduler flushes counts to the H2 database every 5 seconds using JDBC batch statements.

---

## 2. Core Designs & Formulas

### A. Consistent Hashing Routing
To decide which node owns a prefix suggestion list:
- We hash the virtual node identifiers (`Node-ID#Replicas`) and place them on a `TreeMap` ring.
- For a query prefix $K$, we calculate its hash $H = \text{MD5}(K) \pmod{2^{32}}$.
- We search the `TreeMap` for the first key $\ge H$. If none exists, we wrap around to the first entry of the map.
- *Virtual Nodes*: By using 100 virtual nodes per physical node, keys are distributed uniformly, preventing cache node hotspotting.

### B. Recency-Aware Ranking (Trending Searches)
To combine historical query popularity with recent activity, we implement an enhanced scoring formula:
$$S = C_{\text{hist}} + w \cdot C_{\text{recent}}$$
- $C_{\text{hist}}$: The overall all-time count loaded from H2.
- $C_{\text{recent}}$: The search count within a thread-safe sliding window representing the last 10 minutes.
- $w$: A recency weight multiplier (set to `100.0` in this system) to allow short-term spikes to immediately rise to the top of suggestions.
- *Decay*: As time progresses, old searches fall out of the sliding window, causing their score to decay back to the historical baseline count.

### C. Batch Writes
When a user submits a search:
- The count is placed in an in-memory concurrent hash map.
- The database write is postponed.
- Every 5 seconds, or when the buffer has 100 distinct queries, the background writer copy-and-clears the map.
- It splits the queries into database updates (if the query exists in the Trie) and database inserts (if it does not), executing them via JDBC Batch statements.
- This reduces database write calls from $N$ to 1 or 2 statements per flush interval, achieving up to 99% database write reduction under high throughput.

---

## 3. API Documentation

### 1. Fetch Suggestions
* **Endpoint**: `GET /suggest?q=<prefix>&trending=<true/false>`
* **Parameters**:
  - `q`: Search prefix (optional, empty returns top overall queries).
  - `trending`: Enable recency-aware scoring (default: `false`).
* **Response**:
```json
[
  {
    "query": "iphone charger",
    "count": 60000,
    "score": 60000.0,
    "cacheNode": "CacheNode-2 (HIT)"
  }
]
```

### 2. Submit Search
* **Endpoint**: `POST /search?q=<query>` (or JSON body: `{ "query": "..." }`)
* **Response**:
```json
{
  "message": "Searched",
  "query": "iphone charger"
}
```

### 3. Debug Cache Routing
* **Endpoint**: `GET /cache/debug?prefix=<prefix>`
* **Response**:
```json
{
  "prefix": "iph",
  "basic": {
    "key": "basic:iph",
    "nodeId": "CacheNode-3",
    "hash": 1824759492,
    "cached": true
  },
  "trending": {
    "key": "trending:iph",
    "nodeId": "CacheNode-1",
    "hash": 4125867341,
    "cached": false
  }
}
```

### 4. System Metrics
* **Endpoint**: `GET /metrics`
* **Response**: Includes hit rate, average/p95 latency, database reads/writes, logical searches, batch write savings, and individual cache node sizes.

---

## 4. Design Trade-offs & Failure Analysis

1. **Memory vs. Disk (In-Memory Trie)**
   - *Trade-off*: Storing 100,000+ query words in memory consumes RAM (approx 20-30MB) but guarantees sub-millisecond prefix lookups. This is an excellent trade-off for speed.
2. **Freshness vs. Database Write Load**
   - *Trade-off*: Batch writing introduces a 5-second delay before a submitted search is visible in the historical counts of other users' prefix searches. For typeahead, this lag is completely acceptable.
3. **Server Crash Resilience**
   - *Trade-off*: In-memory buffered searches are lost on a sudden crash. However, since typeahead counts do not require transactional ACID guarantees, losing up to 5 seconds of popularity metrics is a worthwhile trade-off for saving 99% of DB write bandwidth.
4. **In-Memory Sliding Window**
   - *Trade-off*: Keeping recent search events in a sliding queue consumes minor memory but eliminates the need to execute heavy aggregation queries (`COUNT/GROUP BY`) on the database for trending calculations.

---

## 5. Local Setup & Execution

### Prerequisites
- **Java 17 or higher** (Java 22 recommended)
- **Maven 3.6 or higher**

### Running the Application
1. Open your terminal and navigate to the project directory:
   ```bash
   cd search_typeahead
   ```
2. Start the Spring Boot application:
   ```bash
   mvn spring-boot:run
   ```
3. On first startup, the application detects an empty database. It will automatically generate **105,000+ unique queries** with Zipfian-distributed counts and seed the H2 file database in ~2 seconds.
4. Open your browser and navigate to:
   ```
   http://localhost:8080
   ```
5. You can now use the search dashboard to view suggestions, toggle trending modes, submit searches, clear caches, and monitor consistent hash routing!

### Running Unit & Integration Tests
Run the automated test suite verifying Trie prefix matching, consistent hash ring node distribution, and batch write database operations:
```bash
mvn test
```

---

## 6. Dashboard Screenshots

Below are the screenshots showcasing the performance dashboard and search workstations:

### 1. Main Search Workspace & Auto-completion
Provides interactive autocompleted prefix suggestions sorted by historical search counts, complete with key lookup latency trackers.
![Search Autocomplete](img/img1.png)

### 2. Consistent Hashing Router & Virtual Node Assignment
Demonstrates the virtual hash ring mapping of routed suggestion requests across Cache Nodes 1 to 4 with live node key sizes.
![Consistent Hash Ring Routing](img/img2.png)

### 3. Asynchronous Write-Batching Savings & DB Performance
Displays the batch-write percentage savings and logical search events versus physical H2 database queries.
![Performance Analytics & Batch Savings](img/img3.png)

### 4. Recency-Aware Trending Searches (Sliding Decay Window)
Captures real-time query surges in the sliding 10-minute window, adjusting suggestion ranks instantly.
![Recency-Aware Trending Mode](img/img4.png)

