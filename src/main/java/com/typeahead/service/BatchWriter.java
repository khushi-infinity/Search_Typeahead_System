package com.typeahead.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

@Service
public class BatchWriter {
    private static final Logger logger = LoggerFactory.getLogger(BatchWriter.class);

    private final JdbcTemplate jdbcTemplate;
    private final QueryTrie queryTrie;
    private final ConsistentHashRouter cacheRouter;

    private final ConcurrentHashMap<String, Integer> buffer;
    
    // Metrics counters
    private final AtomicLong logicalSearches;
    private final AtomicLong dbWrites;
    private final AtomicLong dbReads;

    private static final int BATCH_SIZE_THRESHOLD = 100;

    public BatchWriter(JdbcTemplate jdbcTemplate, QueryTrie queryTrie, ConsistentHashRouter cacheRouter) {
        this.jdbcTemplate = jdbcTemplate;
        this.queryTrie = queryTrie;
        this.cacheRouter = cacheRouter;
        this.buffer = new ConcurrentHashMap<>();
        this.logicalSearches = new AtomicLong(0);
        this.dbWrites = new AtomicLong(0);
        this.dbReads = new AtomicLong(0); // Seed reads count will be added on startup
    }

    /**
     * Submit a search query. It gets aggregated in the buffer.
     */
    public void submitSearch(String query) {
        if (query == null || query.isBlank()) {
            return;
        }
        
        String normalized = query.trim().toLowerCase();
        logicalSearches.incrementAndGet();
        
        buffer.merge(normalized, 1, Integer::sum);
        
        // Trigger immediate flush if threshold is exceeded
        if (buffer.size() >= BATCH_SIZE_THRESHOLD) {
            flushBuffer();
        }
    }

    /**
     * Periodically flush the buffer every 5 seconds.
     */
    @Scheduled(fixedRate = 5000)
    public synchronized void flushScheduled() {
        if (!buffer.isEmpty()) {
            flushBuffer();
        }
    }

    /**
     * Flushes buffered counts to the H2 database and updates the Trie + cache.
     */
    public synchronized void flushBuffer() {
        if (buffer.isEmpty()) {
            return;
        }

        // Copy and clear the buffer
        Map<String, Integer> flushMap = new HashMap<>(buffer);
        buffer.clear();

        long startTime = System.currentTimeMillis();
        
        List<Object[]> updateArgs = new ArrayList<>();
        List<Object[]> insertArgs = new ArrayList<>();
        Map<String, Long> trieUpdates = new HashMap<>();

        for (Map.Entry<String, Integer> entry : flushMap.entrySet()) {
            String query = entry.getKey();
            int increment = entry.getValue();
            
            // Check if query exists using the Trie (to avoid a slow database read check!)
            long currentCountInTrie = queryTrie.getCount(query);
            long newCount = currentCountInTrie + increment;
            
            trieUpdates.put(query, newCount);
            
            if (currentCountInTrie > 0) {
                updateArgs.add(new Object[]{increment, query});
            } else {
                insertArgs.add(new Object[]{query, (long) increment});
            }
        }

        // Execute batch database statements
        int physicalWriteCount = 0;
        if (!updateArgs.isEmpty()) {
            jdbcTemplate.batchUpdate("UPDATE query_counts SET count = count + ? WHERE query = ?", updateArgs);
            physicalWriteCount += updateArgs.size();
        }
        if (!insertArgs.isEmpty()) {
            jdbcTemplate.batchUpdate("INSERT INTO query_counts (query, count) VALUES (?, ?)", insertArgs);
            physicalWriteCount += insertArgs.size();
        }

        // Update database writes metrics
        dbWrites.addAndGet(physicalWriteCount);

        // Update Trie in memory in batch
        queryTrie.batchInsert(trieUpdates);

        // Invalidate cache entries for all prefixes of modified queries
        for (String query : flushMap.keySet()) {
            invalidatePrefixes(query);
        }

        long elapsed = System.currentTimeMillis() - startTime;
        logger.info("Flushed {} queries to database ({} updates, {} inserts) in {} ms. Saved {} database writes.",
                flushMap.size(), updateArgs.size(), insertArgs.size(), elapsed,
                (logicalSearches.get() - dbWrites.get()));
    }

    /**
     * Invalidate prefixes of a query in the cache ring.
     * E.g. for "java", invalidate "", "j", "ja", "jav", "java"
     */
    private void invalidatePrefixes(String query) {
        // Also invalidate root cache
        cacheRouter.invalidate("");
        
        StringBuilder prefix = new StringBuilder();
        for (int i = 0; i < query.length(); i++) {
            prefix.append(query.charAt(i));
            cacheRouter.invalidate(prefix.toString());
        }
    }

    public long getLogicalSearches() {
        return logicalSearches.get();
    }

    public long getDbWrites() {
        return dbWrites.get();
    }

    public long getDbReads() {
        return dbReads.get();
    }

    public void incrementDbReads(long count) {
        dbReads.addAndGet(count);
    }
}
