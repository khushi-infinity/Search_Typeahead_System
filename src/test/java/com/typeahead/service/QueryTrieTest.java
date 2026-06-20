package com.typeahead.service;

import com.typeahead.model.QuerySuggestion;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

public class QueryTrieTest {

    private QueryTrie queryTrie;

    @BeforeEach
    public void setUp() {
        queryTrie = new QueryTrie();
    }

    @Test
    public void testInsertAndGetCount() {
        queryTrie.insert("iphone", 100);
        queryTrie.insert("iphone pro", 150);

        assertEquals(100, queryTrie.getCount("iphone"));
        assertEquals(150, queryTrie.getCount("iphone pro"));
        assertEquals(0, queryTrie.getCount("iphone mini"));
    }

    @Test
    public void testSearchPrefixMatching() {
        queryTrie.insert("apple", 100);
        queryTrie.insert("apple watch", 150);
        queryTrie.insert("apricot", 50);
        queryTrie.insert("banana", 200);

        List<QuerySuggestion> suggestions = queryTrie.searchPrefix("ap");
        
        assertEquals(3, suggestions.size());
        
        // Assert sorting: "apple watch" (150) -> "apple" (100) -> "apricot" (50)
        assertEquals("apple watch", suggestions.get(0).getQuery());
        assertEquals("apple", suggestions.get(1).getQuery());
        assertEquals("apricot", suggestions.get(2).getQuery());
    }

    @Test
    public void testEmptyPrefixReturnsTopOverall() {
        Map<String, Long> queryCounts = new HashMap<>();
        queryCounts.put("java", 500L);
        queryCounts.put("python", 400L);
        queryCounts.put("javascript", 600L);
        queryCounts.put("rust", 300L);

        queryTrie.batchInsert(queryCounts);

        // Empty prefix query
        List<QuerySuggestion> topOverall = queryTrie.searchPrefix("");

        assertEquals(4, topOverall.size());
        assertEquals("javascript", topOverall.get(0).getQuery());
        assertEquals("java", topOverall.get(1).getQuery());
        assertEquals("python", topOverall.get(2).getQuery());
        assertEquals("rust", topOverall.get(3).getQuery());
    }
}
