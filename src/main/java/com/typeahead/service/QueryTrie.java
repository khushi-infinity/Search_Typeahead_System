package com.typeahead.service;

import com.typeahead.model.QuerySuggestion;
import org.springframework.stereotype.Service;

import java.util.*;
import java.util.concurrent.locks.ReentrantReadWriteLock;

@Service
public class QueryTrie {
    private final TrieNode root;
    private final ReentrantReadWriteLock rwLock;
    private final List<QuerySuggestion> topOverallPopular;

    public QueryTrie() {
        this.root = new TrieNode();
        this.rwLock = new ReentrantReadWriteLock();
        this.topOverallPopular = new ArrayList<>();
    }

    /**
     * Inserts or updates a query count in the Trie.
     */
    public void insert(String query, long count) {
        if (query == null || query.isBlank()) {
            return;
        }
        
        String normalized = query.trim().toLowerCase();
        
        rwLock.writeLock().lock();
        try {
            TrieNode current = root;
            for (char ch : normalized.toCharArray()) {
                current.getChildren().computeIfAbsent(ch, k -> new TrieNode());
                current = current.getChildren().get(ch);
            }
            current.setQuery(normalized);
            current.setCount(count);
            
            // Re-calculate top overall popular searches (lazy approach: will do after batch write flushes,
            // but we can also maintain it here by checking if it belongs in the top 10)
            updateTopOverallPopular(normalized, count);
        } finally {
            rwLock.writeLock().unlock();
        }
    }

    /**
     * Batch insert queries and then rebuild the top overall popular list.
     */
    public void batchInsert(Map<String, Long> queryCounts) {
        rwLock.writeLock().lock();
        try {
            for (Map.Entry<String, Long> entry : queryCounts.entrySet()) {
                String query = entry.getKey();
                long count = entry.getValue();
                
                TrieNode current = root;
                for (char ch : query.toCharArray()) {
                    current.getChildren().computeIfAbsent(ch, k -> new TrieNode());
                    current = current.getChildren().get(ch);
                }
                current.setQuery(query);
                current.setCount(count);
            }
            
            // Rebuild the top 10 overall queries
            rebuildTopOverallPopular();
        } finally {
            rwLock.writeLock().unlock();
        }
    }

    /**
     * Retrieves up to 10 suggestions matching the prefix, sorted by count.
     */
    public List<QuerySuggestion> searchPrefix(String prefix) {
        if (prefix == null || prefix.trim().isEmpty()) {
            rwLock.readLock().lock();
            try {
                // Return a copy of the precomputed top overall queries
                return new ArrayList<>(topOverallPopular);
            } finally {
                rwLock.readLock().unlock();
            }
        }

        String normalized = prefix.trim().toLowerCase();
        List<QuerySuggestion> results = new ArrayList<>();

        rwLock.readLock().lock();
        try {
            TrieNode current = root;
            for (char ch : normalized.toCharArray()) {
                current = current.getChildren().get(ch);
                if (current == null) {
                    return results; // No match found
                }
            }

            // Prefix node found, gather all descendants
            List<TrieNode> leafNodes = new ArrayList<>();
            collectAllWords(current, leafNodes);

            // Sort by count descending and take top 10
            leafNodes.sort((a, b) -> Long.compare(b.getCount(), a.getCount()));
            int limit = Math.min(10, leafNodes.size());
            for (int i = 0; i < limit; i++) {
                TrieNode node = leafNodes.get(i);
                results.add(new QuerySuggestion(node.getQuery(), node.getCount(), node.getCount(), "N/A"));
            }
        } finally {
            rwLock.readLock().unlock();
        }

        return results;
    }

    /**
     * Recursively collects all query nodes in the subtree.
     */
    private void collectAllWords(TrieNode node, List<TrieNode> results) {
        if (node.getQuery() != null) {
            results.add(node);
        }
        for (TrieNode child : node.getChildren().values()) {
            collectAllWords(child, results);
        }
    }

    /**
     * Helper to keep the top 10 overall list updated during single inserts.
     */
    private void updateTopOverallPopular(String query, long count) {
        // Remove existing if present
        topOverallPopular.removeIf(qs -> qs.getQuery().equals(query));
        
        // Add new
        topOverallPopular.add(new QuerySuggestion(query, count, count, "N/A"));
        
        // Sort descending
        topOverallPopular.sort((a, b) -> Double.compare(b.getScore(), a.getScore()));
        
        // Truncate to size 10
        if (topOverallPopular.size() > 10) {
            topOverallPopular.remove(10);
        }
    }

    /**
     * Rebuilds the top 10 overall popular searches list from scratch.
     * Must be called under write lock.
     */
    private void rebuildTopOverallPopular() {
        List<TrieNode> allNodes = new ArrayList<>();
        collectAllWords(root, allNodes);
        
        // Sort descending by count
        allNodes.sort((a, b) -> Long.compare(b.getCount(), a.getCount()));
        
        topOverallPopular.clear();
        int limit = Math.min(10, allNodes.size());
        for (int i = 0; i < limit; i++) {
            TrieNode node = allNodes.get(i);
            topOverallPopular.add(new QuerySuggestion(node.getQuery(), node.getCount(), node.getCount(), "N/A"));
        }
    }

    /**
     * Gets the count of a specific query. Returns 0 if query not found.
     */
    public long getCount(String query) {
        if (query == null) return 0;
        String normalized = query.trim().toLowerCase();
        
        rwLock.readLock().lock();
        try {
            TrieNode current = root;
            for (char ch : normalized.toCharArray()) {
                current = current.getChildren().get(ch);
                if (current == null) {
                    return 0;
                }
            }
            return current.getQuery() != null ? current.getCount() : 0;
        } finally {
            rwLock.readLock().unlock();
        }
    }
}
