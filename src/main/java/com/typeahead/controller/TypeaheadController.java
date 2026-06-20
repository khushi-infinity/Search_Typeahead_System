package com.typeahead.controller;

import com.typeahead.model.Metrics;
import com.typeahead.model.QuerySuggestion;
import com.typeahead.service.SearchService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

@RestController
@CrossOrigin(origins = "*") // Allow frontend to connect if hosted separately
public class TypeaheadController {

    private final SearchService searchService;

    public TypeaheadController(SearchService searchService) {
        this.searchService = searchService;
    }

    /**
     * GET /suggest?q=<prefix>&trending=true/false
     * Fetches up to 10 prefix-matching suggestions.
     */
    @GetMapping("/suggest")
    public ResponseEntity<List<QuerySuggestion>> suggest(
            @RequestParam(value = "q", required = false, defaultValue = "") String prefix,
            @RequestParam(value = "trending", required = false, defaultValue = "false") boolean trending) {
        
        List<QuerySuggestion> suggestions = searchService.getSuggestions(prefix, trending);
        return ResponseEntity.ok(suggestions);
    }

    /**
     * POST /search?q=<query>
     * Submit a search query. Accepts query parameter or JSON body.
     */
    @PostMapping("/search")
    public ResponseEntity<Map<String, String>> search(
            @RequestParam(value = "q", required = false) String queryParam,
            @RequestBody(required = false) Map<String, String> body) {
        
        String query = queryParam;
        if (query == null && body != null) {
            query = body.get("query");
            if (query == null) {
                query = body.get("q"); // fallback
            }
        }

        if (query == null || query.trim().isEmpty()) {
            Map<String, String> error = new HashMap<>();
            error.put("error", "Query parameter 'q' or JSON field 'query' is required");
            return ResponseEntity.badRequest().body(error);
        }

        searchService.submitSearch(query);

        Map<String, String> response = new HashMap<>();
        response.put("message", "Searched");
        response.put("query", query);
        return ResponseEntity.ok(response);
    }

    /**
     * GET /cache/debug?prefix=<prefix>
     * Debug which cache node is responsible for the prefix.
     */
    @GetMapping("/cache/debug")
    public ResponseEntity<Map<String, Object>> cacheDebug(
            @RequestParam(value = "prefix", required = false, defaultValue = "") String prefix) {
        
        Map<String, Object> debugInfo = searchService.getCacheDebugInfo(prefix);
        return ResponseEntity.ok(debugInfo);
    }

    /**
     * GET /metrics
     * Get system-wide cache, DB, and latency metrics.
     */
    @GetMapping("/metrics")
    public ResponseEntity<Metrics> getMetrics() {
        return ResponseEntity.ok(searchService.getSystemMetrics());
    }

    /**
     * POST /metrics/clear-cache
     * Utility to clear all cache nodes.
     */
    @PostMapping("/metrics/clear-cache")
    public ResponseEntity<Map<String, String>> clearCache() {
        searchService.clearAllCaches();
        Map<String, String> response = new HashMap<>();
        response.put("message", "Caches successfully cleared.");
        return ResponseEntity.ok(response);
    }

    /**
     * GET /trending
     * Get list of top recent trending queries.
     */
    @GetMapping("/trending")
    public ResponseEntity<List<String>> getTrending() {
        return ResponseEntity.ok(searchService.getTrendingQueries());
    }
}
