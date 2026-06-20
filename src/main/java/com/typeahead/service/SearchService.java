package com.typeahead.service;

import com.typeahead.model.Metrics;
import com.typeahead.model.QuerySuggestion;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.CommandLineRunner;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicLong;

@Service
@Order(2)
public class SearchService implements CommandLineRunner {

    private static final Logger logger = LoggerFactory.getLogger(SearchService.class);

    private final JdbcTemplate jdbcTemplate;
    private final QueryTrie queryTrie;
    private final ConsistentHashRouter cacheRouter;
    private final BatchWriter batchWriter;

    // Cache hit / miss counters
    private final AtomicLong cacheHits = new AtomicLong(0);
    private final AtomicLong cacheMisses = new AtomicLong(0);

    // Recent search events sliding window (10 minutes = 600,000 ms)
    private static final long TRENDING_WINDOW_MS = 600000;
    private final ConcurrentLinkedDeque<SearchEvent> recentSearches = new ConcurrentLinkedDeque<>();

    // Latency tracking samples (max 1000)
    private final ConcurrentLinkedQueue<Long> latencySamples = new ConcurrentLinkedQueue<>();
    private static final int MAX_LATENCY_SAMPLES = 1000;

    public SearchService(JdbcTemplate jdbcTemplate, QueryTrie queryTrie, 
                         ConsistentHashRouter cacheRouter, BatchWriter batchWriter) {
        this.jdbcTemplate = jdbcTemplate;
        this.queryTrie = queryTrie;
        this.cacheRouter = cacheRouter;
        this.batchWriter = batchWriter;
    }

    /**
     * Load the in-memory Trie index from the database on startup.
     */
    @Override
    public void run(String... args) throws Exception {
        logger.info("Loading query-count data from database into in-memory Trie...");
        long startTime = System.currentTimeMillis();

        // Count how many records we have
        Integer totalRecords = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM query_counts", Integer.class);
        if (totalRecords == null || totalRecords == 0) {
            logger.warn("No queries found in the database to load.");
            return;
        }

        // Increment dbReads metric by totalRecords (on startup read)
        batchWriter.incrementDbReads(totalRecords);

        // Fetch records in blocks of 20,000 to prevent OOM / large query issues
        int limit = 20000;
        int offset = 0;
        Map<String, Long> queryCounts = new HashMap<>();

        while (offset < totalRecords) {
            List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                "SELECT query, count FROM query_counts LIMIT ? OFFSET ?", 
                limit, offset
            );
            
            for (Map<String, Object> row : rows) {
                String query = (String) row.get("query");
                Long count = ((Number) row.get("count")).longValue();
                queryCounts.put(query, count);
            }
            
            queryTrie.batchInsert(queryCounts);
            queryCounts.clear();
            offset += limit;
            logger.info("Loaded {} / {} queries...", Math.min(offset, totalRecords), totalRecords);
        }

        long endTime = System.currentTimeMillis();
        logger.info("Successfully loaded Trie index in {} ms.", (endTime - startTime));
    }

    /**
     * Fetch prefix suggestions. Utilizes consistent hashing cache nodes before falling back to Trie.
     */
    public List<QuerySuggestion> getSuggestions(String prefix, boolean recencyAware) {
        long startTimeNs = System.nanoTime();
        
        String cleanPrefix = prefix == null ? "" : prefix.trim().toLowerCase();
        
        // Cache Key incorporates the mode to prevent caching collisions between Basic/Trending modes
        String cacheKey = (recencyAware ? "trending:" : "basic:") + cleanPrefix;
        
        // Consistent hash routing to cache node
        CacheNode node = cacheRouter.route(cacheKey);
        List<QuerySuggestion> suggestions = null;

        if (node != null) {
            suggestions = node.get(cacheKey);
        }

        if (suggestions != null) {
            // Cache Hit!
            cacheHits.incrementAndGet();
            // Tag with the responsible node name for frontend display
            for (QuerySuggestion s : suggestions) {
                s.setCacheNode(node.getNodeId() + " (HIT)");
            }
        } else {
            // Cache Miss!
            cacheMisses.incrementAndGet();
            
            if (recencyAware) {
                // Enhanced recency ranking
                suggestions = getRecencyAwareSuggestions(cleanPrefix);
            } else {
                // Basic ranking (historical counts)
                suggestions = queryTrie.searchPrefix(cleanPrefix);
            }
            
            // Cache the result in the routed cache node
            if (node != null) {
                node.put(cacheKey, suggestions);
            }
            
            // Tag with node name
            if (suggestions != null) {
                for (QuerySuggestion s : suggestions) {
                    s.setCacheNode(node != null ? node.getNodeId() + " (MISS)" : "N/A");
                }
            }
        }

        long elapsedNs = System.nanoTime() - startTimeNs;
        recordLatency(elapsedNs);

        return suggestions != null ? suggestions : Collections.emptyList();
    }

    /**
     * Search submission: places in the batch writer buffer and sliding window.
     */
    public void submitSearch(String query) {
        if (query == null || query.isBlank()) {
            return;
        }
        
        String normalized = query.trim().toLowerCase();
        
        // Add to batch writer (for DB persistence)
        batchWriter.submitSearch(normalized);
        
        // Add to trending sliding window in memory
        recentSearches.addLast(new SearchEvent(normalized, System.currentTimeMillis()));
        
        // Prune old searches in sliding window
        pruneRecentSearches();
    }

    /**
     * Compute suggestions by combining historical counts with recent spikes.
     */
    private List<QuerySuggestion> getRecencyAwareSuggestions(String prefix) {
        // 1. Get all matches from Trie (has historical counts)
        List<QuerySuggestion> matches = queryTrie.searchPrefix(prefix);
        if (matches.isEmpty()) {
            return matches;
        }

        // 2. Count occurrences of these matches in the recent searches window
        pruneRecentSearches();
        Map<String, Integer> recentCounts = new HashMap<>();
        for (SearchEvent event : recentSearches) {
            recentCounts.merge(event.query, 1, Integer::sum);
        }

        // 3. Compute score = historical_count + Weight * recent_count
        // Weight is 100.0, prioritizing recent surges.
        double recencyWeight = 100.0;
        List<QuerySuggestion> recencyScored = new ArrayList<>();
        
        for (QuerySuggestion base : matches) {
            int recentCount = recentCounts.getOrDefault(base.getQuery(), 0);
            double combinedScore = base.getCount() + (recencyWeight * recentCount);
            
            QuerySuggestion scored = new QuerySuggestion(
                base.getQuery(), 
                base.getCount(), 
                combinedScore, 
                "N/A"
            );
            recencyScored.add(scored);
        }

        // 4. Re-sort by combined score descending
        recencyScored.sort((a, b) -> Double.compare(b.getScore(), a.getScore()));
        
        // Return top 10
        return recencyScored.subList(0, Math.min(10, recencyScored.size()));
    }

    /**
     * Clean up recent searches older than TRENDING_WINDOW_MS.
     */
    private void pruneRecentSearches() {
        long boundary = System.currentTimeMillis() - TRENDING_WINDOW_MS;
        while (!recentSearches.isEmpty() && recentSearches.peekFirst().timestamp < boundary) {
            recentSearches.pollFirst();
        }
    }

    /**
     * Periodically clean up sliding window events in background every 10 seconds.
     */
    @Scheduled(fixedRate = 10000)
    public void scheduledCleanup() {
        pruneRecentSearches();
    }

    /**
     * Get debug metrics about cache routing.
     */
    public Map<String, Object> getCacheDebugInfo(String prefix) {
        String cleanPrefix = prefix == null ? "" : prefix.trim().toLowerCase();
        
        // We'll debug both basic and trending keys
        String basicKey = "basic:" + cleanPrefix;
        String trendingKey = "trending:" + cleanPrefix;
        
        CacheNode basicNode = cacheRouter.route(basicKey);
        CacheNode trendingNode = cacheRouter.route(trendingKey);
        
        Map<String, Object> debug = new LinkedHashMap<>();
        debug.put("prefix", cleanPrefix);
        
        Map<String, Object> basicInfo = new LinkedHashMap<>();
        basicInfo.put("key", basicKey);
        basicInfo.put("nodeId", basicNode != null ? basicNode.getNodeId() : "None");
        basicInfo.put("hash", basicNode != null ? cacheRouter.hash(basicKey) : 0);
        basicInfo.put("cached", basicNode != null && basicNode.get(basicKey) != null);
        debug.put("basic", basicInfo);

        Map<String, Object> trendingInfo = new LinkedHashMap<>();
        trendingInfo.put("key", trendingKey);
        trendingInfo.put("nodeId", trendingNode != null ? trendingNode.getNodeId() : "None");
        trendingInfo.put("hash", trendingNode != null ? cacheRouter.hash(trendingKey) : 0);
        trendingInfo.put("cached", trendingNode != null && trendingNode.get(trendingKey) != null);
        debug.put("trending", trendingInfo);

        return debug;
    }

    /**
     * Calculate and return system-wide performance metrics.
     */
    public Metrics getSystemMetrics() {
        Metrics m = new Metrics();
        
        long hits = cacheHits.get();
        long misses = cacheMisses.get();
        long total = hits + misses;
        
        m.setTotalRequests(total);
        m.setCacheHits(hits);
        m.setCacheMisses(misses);
        m.setCacheHitRate(total == 0 ? 0.0 : (double) hits / total);
        
        m.setDbReads(batchWriter.getDbReads());
        m.setDbWrites(batchWriter.getDbWrites());
        m.setLogicalSearches(batchWriter.getLogicalSearches());
        
        long savedWrites = m.getLogicalSearches() - m.getDbWrites();
        m.setBatchWriteSavings(m.getLogicalSearches() == 0 ? 0.0 : (double) savedWrites / m.getLogicalSearches());
        
        // Latency calculations
        List<Long> samples = new ArrayList<>(latencySamples);
        if (samples.isEmpty()) {
            m.setAvgLatencyMs(0.0);
            m.setP95LatencyMs(0.0);
        } else {
            double sum = 0;
            for (long s : samples) {
                sum += s;
            }
            m.setAvgLatencyMs((sum / samples.size()) / 1_000_000.0); // convert to ms
            
            List<Long> sorted = new ArrayList<>(samples);
            Collections.sort(sorted);
            int p95Index = (int) Math.ceil(0.95 * sorted.size()) - 1;
            p95Index = Math.max(0, Math.min(p95Index, sorted.size() - 1));
            m.setP95LatencyMs(sorted.get(p95Index) / 1_000_000.0);
        }
        
        // Cache node details
        Map<String, Integer> cacheSizes = new LinkedHashMap<>();
        for (CacheNode node : cacheRouter.getPhysicalNodes()) {
            cacheSizes.put(node.getNodeId(), node.size());
        }
        m.setCacheNodeSizes(cacheSizes);
        
        return m;
    }

    private void recordLatency(long latencyNs) {
        latencySamples.add(latencyNs);
        if (latencySamples.size() > MAX_LATENCY_SAMPLES) {
            latencySamples.poll();
        }
    }

    /**
     * Helper list of trending searches overall.
     */
    public List<String> getTrendingQueries() {
        Map<String, Integer> recentCounts = new HashMap<>();
        for (SearchEvent event : recentSearches) {
            recentCounts.merge(event.query, 1, Integer::sum);
        }
        
        List<Map.Entry<String, Integer>> sorted = new ArrayList<>(recentCounts.entrySet());
        sorted.sort((a, b) -> Integer.compare(b.getValue(), a.getValue()));
        
        List<String> trending = new ArrayList<>();
        int limit = Math.min(5, sorted.size());
        for (int i = 0; i < limit; i++) {
            trending.add(sorted.get(i).getKey() + " (" + sorted.get(i).getValue() + " recent)");
        }
        return trending;
    }

    public void clearAllCaches() {
        cacheRouter.clearAllCaches();
        cacheHits.set(0);
        cacheMisses.set(0);
    }

    private static class SearchEvent {
        final String query;
        final long timestamp;

        SearchEvent(String query, long timestamp) {
            this.query = query;
            this.timestamp = timestamp;
        }
    }
}
