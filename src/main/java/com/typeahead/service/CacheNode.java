package com.typeahead.service;

import com.typeahead.model.QuerySuggestion;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public class CacheNode {
    private final String nodeId;
    private final Map<String, CacheEntry> cacheStore;
    private static final long TTL_MS = 60000; // 60 seconds TTL

    public CacheNode(String nodeId) {
        this.nodeId = nodeId;
        this.cacheStore = new ConcurrentHashMap<>();
    }

    public String getNodeId() {
        return nodeId;
    }

    /**
     * Retrieve cached suggestions. Returns null on miss or expiry.
     */
    public List<QuerySuggestion> get(String prefix) {
        CacheEntry entry = cacheStore.get(prefix);
        if (entry == null) {
            return null;
        }

        if (entry.isExpired()) {
            cacheStore.remove(prefix); // Evict expired entry
            return null;
        }

        return entry.getSuggestions();
    }

    /**
     * Cache suggestions for a prefix.
     */
    public void put(String prefix, List<QuerySuggestion> suggestions) {
        cacheStore.put(prefix, new CacheEntry(suggestions, System.currentTimeMillis() + TTL_MS));
    }

    /**
     * Explicitly invalidate a prefix key.
     */
    public void invalidate(String prefix) {
        cacheStore.remove(prefix);
    }

    /**
     * Clear all cached entries.
     */
    public void clear() {
        cacheStore.clear();
    }

    /**
     * Returns the number of unexpired cached keys.
     */
    public int size() {
        // Clean up expired keys before returning size
        long now = System.currentTimeMillis();
        cacheStore.entrySet().removeIf(entry -> entry.getValue().expireTime < now);
        return cacheStore.size();
    }

    private static class CacheEntry {
        private final List<QuerySuggestion> suggestions;
        private final long expireTime;

        public CacheEntry(List<QuerySuggestion> suggestions, long expireTime) {
            this.suggestions = suggestions;
            this.expireTime = expireTime;
        }

        public List<QuerySuggestion> getSuggestions() {
            return suggestions;
        }

        public boolean isExpired() {
            return System.currentTimeMillis() > expireTime;
        }
    }
}
