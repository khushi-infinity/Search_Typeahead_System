package com.typeahead.service;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
public class BatchWriterTest {

    @Autowired
    private BatchWriter batchWriter;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private QueryTrie queryTrie;

    @Test
    public void testBatchWritesAggregationAndFlush() {
        String testQuery = "test_batch_query";

        // Clean up any test database residue
        jdbcTemplate.update("DELETE FROM query_counts WHERE query = ?", testQuery);
        
        // Submit search multiple times (5 times)
        for (int i = 0; i < 5; i++) {
            batchWriter.submitSearch(testQuery);
        }

        // Before flushing, check if query exists in the database
        // It shouldn't exist since it's buffered in memory
        Integer dbCountBefore = jdbcTemplate.query(
            "SELECT count FROM query_counts WHERE query = ?", 
            rs -> rs.next() ? rs.getInt("count") : null, 
            testQuery
        );
        assertNull(dbCountBefore, "Buffer should not write to database immediately");

        // Execute batch write flush
        batchWriter.flushBuffer();

        // Now verify it has been written to H2 database and Trie in memory
        Integer dbCountAfter = jdbcTemplate.queryForObject(
            "SELECT count FROM query_counts WHERE query = ?", 
            Integer.class, 
            testQuery
        );
        assertEquals(5, dbCountAfter, "Batch should write count of 5 to DB");
        assertEquals(5, queryTrie.getCount(testQuery), "Batch should sync count of 5 to Trie");

        // Submit 2 more times to the buffer
        batchWriter.submitSearch(testQuery);
        batchWriter.submitSearch(testQuery);

        // Flush again
        batchWriter.flushBuffer();

        // Check if DB count was aggregated and incremented correctly
        Integer dbCountFinal = jdbcTemplate.queryForObject(
            "SELECT count FROM query_counts WHERE query = ?", 
            Integer.class, 
            testQuery
        );
        assertEquals(7, dbCountFinal, "Database count should be merged and updated to 7");
        assertEquals(7, queryTrie.getCount(testQuery), "Trie count should be updated to 7");
        
        // Clean up test entry
        jdbcTemplate.update("DELETE FROM query_counts WHERE query = ?", testQuery);
    }
}
