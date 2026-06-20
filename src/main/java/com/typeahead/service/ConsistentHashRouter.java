package com.typeahead.service;

import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;

@Service
public class ConsistentHashRouter {
    private final TreeMap<Integer, CacheNode> ring;
    private final List<CacheNode> physicalNodes;
    private static final int VIRTUAL_NODES_PER_PHYSICAL = 100;

    public ConsistentHashRouter() {
        this.ring = new TreeMap<>();
        this.physicalNodes = new ArrayList<>();
        
        // Initialize 4 logical physical nodes
        for (int i = 1; i <= 4; i++) {
            CacheNode node = new CacheNode("CacheNode-" + i);
            physicalNodes.add(node);
            addNode(node);
        }
    }

    /**
     * Add physical node virtual replicas to the hash ring.
     */
    private void addNode(CacheNode node) {
        for (int i = 0; i < VIRTUAL_NODES_PER_PHYSICAL; i++) {
            String virtualNodeKey = node.getNodeId() + "#" + i;
            int hash = hash(virtualNodeKey);
            ring.put(hash, node);
        }
    }

    /**
     * Hash function that maps any string to a 32-bit integer using MD5.
     */
    public int hash(String key) {
        try {
            MessageDigest md = MessageDigest.getInstance("MD5");
            byte[] bytes = md.digest(key.getBytes(StandardCharsets.UTF_8));
            // Convert first 4 bytes of MD5 digest to an integer
            return ((bytes[3] & 0xFF) << 24) |
                   ((bytes[2] & 0xFF) << 16) |
                   ((bytes[1] & 0xFF) << 8)  |
                   (bytes[0] & 0xFF);
        } catch (NoSuchAlgorithmException e) {
            // Fallback hash
            return key.hashCode();
        }
    }

    /**
     * Route a search prefix key to its designated CacheNode.
     */
    public CacheNode route(String key) {
        if (ring.isEmpty()) {
            return null;
        }
        
        int hash = hash(key);
        SortedMap<Integer, CacheNode> tailMap = ring.tailMap(hash);
        
        // If tailMap is empty, wrap around to first node
        int nodeHash = tailMap.isEmpty() ? ring.firstKey() : tailMap.firstKey();
        return ring.get(nodeHash);
    }

    public List<CacheNode> getPhysicalNodes() {
        return physicalNodes;
    }

    public void clearAllCaches() {
        for (CacheNode node : physicalNodes) {
            node.clear();
        }
    }

    /**
     * Invalidates a prefix cache entry across the routed node.
     */
    public void invalidate(String prefix) {
        CacheNode targetNode = route(prefix);
        if (targetNode != null) {
            targetNode.invalidate(prefix);
        }
    }
}
