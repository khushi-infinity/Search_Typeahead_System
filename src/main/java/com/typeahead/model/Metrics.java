package com.typeahead.model;

import java.util.Map;

public class Metrics {
    private long totalRequests;
    private long cacheHits;
    private long cacheMisses;
    private double cacheHitRate;
    private long dbReads;
    private long dbWrites;
    private long logicalSearches;
    private double batchWriteSavings;
    private double avgLatencyMs;
    private double p95LatencyMs;
    private Map<String, Integer> cacheNodeSizes;

    public Metrics() {}

    public long getTotalRequests() {
        return totalRequests;
    }

    public void setTotalRequests(long totalRequests) {
        this.totalRequests = totalRequests;
    }

    public long getCacheHits() {
        return cacheHits;
    }

    public void setCacheHits(long cacheHits) {
        this.cacheHits = cacheHits;
    }

    public long getCacheMisses() {
        return cacheMisses;
    }

    public void setCacheMisses(long cacheMisses) {
        this.cacheMisses = cacheMisses;
    }

    public double getCacheHitRate() {
        return cacheHitRate;
    }

    public void setCacheHitRate(double cacheHitRate) {
        this.cacheHitRate = cacheHitRate;
    }

    public long getDbReads() {
        return dbReads;
    }

    public void setDbReads(long dbReads) {
        this.dbReads = dbReads;
    }

    public long getDbWrites() {
        return dbWrites;
    }

    public void setDbWrites(long dbWrites) {
        this.dbWrites = dbWrites;
    }

    public long getLogicalSearches() {
        return logicalSearches;
    }

    public void setLogicalSearches(long logicalSearches) {
        this.logicalSearches = logicalSearches;
    }

    public double getBatchWriteSavings() {
        return batchWriteSavings;
    }

    public void setBatchWriteSavings(double batchWriteSavings) {
        this.batchWriteSavings = batchWriteSavings;
    }

    public double getAvgLatencyMs() {
        return avgLatencyMs;
    }

    public void setAvgLatencyMs(double avgLatencyMs) {
        this.avgLatencyMs = avgLatencyMs;
    }

    public double getP95LatencyMs() {
        return p95LatencyMs;
    }

    public void setP95LatencyMs(double p95LatencyMs) {
        this.p95LatencyMs = p95LatencyMs;
    }

    public Map<String, Integer> getCacheNodeSizes() {
        return cacheNodeSizes;
    }

    public void setCacheNodeSizes(Map<String, Integer> cacheNodeSizes) {
        this.cacheNodeSizes = cacheNodeSizes;
    }
}
