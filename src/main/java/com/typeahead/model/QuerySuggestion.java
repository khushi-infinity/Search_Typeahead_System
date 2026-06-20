package com.typeahead.model;

public class QuerySuggestion {
    private String query;
    private long count;
    private double score;
    private String cacheNode;

    public QuerySuggestion() {}

    public QuerySuggestion(String query, long count, double score, String cacheNode) {
        this.query = query;
        this.count = count;
        this.score = score;
        this.cacheNode = cacheNode;
    }

    public String getQuery() {
        return query;
    }

    public void setQuery(String query) {
        this.query = query;
    }

    public long getCount() {
        return count;
    }

    public void setCount(long count) {
        this.count = count;
    }

    public double getScore() {
        return score;
    }

    public void setScore(double score) {
        this.score = score;
    }

    public String getCacheNode() {
        return cacheNode;
    }

    public void setCacheNode(String cacheNode) {
        this.cacheNode = cacheNode;
    }
}
