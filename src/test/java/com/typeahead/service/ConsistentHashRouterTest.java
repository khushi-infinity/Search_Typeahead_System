package com.typeahead.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

public class ConsistentHashRouterTest {

    private ConsistentHashRouter router;

    @BeforeEach
    public void setUp() {
        router = new ConsistentHashRouter();
    }

    @Test
    public void testConsistentRouting() {
        String key1 = "basic:iphone";
        String key2 = "trending:java";

        CacheNode node1a = router.route(key1);
        CacheNode node1b = router.route(key1);
        
        CacheNode node2a = router.route(key2);
        CacheNode node2b = router.route(key2);

        assertNotNull(node1a);
        assertNotNull(node2a);
        
        // Consistent routing: key must map to the exact same node instance across lookups
        assertEquals(node1a.getNodeId(), node1b.getNodeId());
        assertEquals(node2a.getNodeId(), node2b.getNodeId());
    }

    @Test
    public void testUniformDistribution() {
        // Run a distribution test over 2,000 distinct prefix keys
        Map<String, Integer> routeCounts = new HashMap<>();
        
        for (int i = 0; i < 2000; i++) {
            String key = "basic:prefix_" + i;
            CacheNode target = router.route(key);
            routeCounts.merge(target.getNodeId(), 1, Integer::sum);
        }

        // We have 4 physical nodes
        assertEquals(4, routeCounts.size());

        // Check that each node got a healthy share of keys (ideal average is 500, we check that no node is starved)
        for (Map.Entry<String, Integer> entry : routeCounts.entrySet()) {
            int keysOnNode = entry.getValue();
            // Verify that distribution is reasonably balanced (e.g. between 350 and 650 keys)
            assertTrue(keysOnNode >= 350, "Node " + entry.getKey() + " has only " + keysOnNode + " keys (distribution imbalance)");
            assertTrue(keysOnNode <= 650, "Node " + entry.getKey() + " has too many " + keysOnNode + " keys (distribution imbalance)");
        }
    }
}
