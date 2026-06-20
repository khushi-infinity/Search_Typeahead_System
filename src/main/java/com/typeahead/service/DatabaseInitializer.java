package com.typeahead.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.CommandLineRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.util.*;

@Component
@Order(1)
public class DatabaseInitializer implements CommandLineRunner {

    private static final Logger logger = LoggerFactory.getLogger(DatabaseInitializer.class);
    private final JdbcTemplate jdbcTemplate;

    public DatabaseInitializer(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public void run(String... args) throws Exception {
        logger.info("Initializing database schema...");
        
        // Create table if not exists
        jdbcTemplate.execute(
            "CREATE TABLE IF NOT EXISTS query_counts (" +
            "query VARCHAR(255) PRIMARY KEY, " +
            "count BIGINT NOT NULL" +
            ")"
        );

        // Check if data already exists
        Integer count = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM query_counts", Integer.class);
        if (count != null && count > 0) {
            logger.info("Database already seeded with {} queries.", count);
            return;
        }

        logger.info("Database is empty. Generating 105,000 synthetic queries with Zipfian counts...");
        long startTime = System.currentTimeMillis();

        List<String> vocabulary = Arrays.asList(
            // Adjectives / Prefixes
            "best", "cheap", "top", "latest", "how to", "easy", "free", "premium", "modern", "simple", 
            "ultimate", "fast", "custom", "online", "official", "quick", "complete", "new", "secure", "local",
            // Tech Subjects
            "java", "python", "javascript", "react", "springboot", "c++", "rust", "html", "css", "sql", 
            "docker", "kubernetes", "aws", "git", "machinelearning", "ai", "chatgpt", "typescript", "django", "nodejs",
            "redis", "mongodb", "postgres", "mysql", "nosql", "database", "graphql", "restapi", "websocket", "microservice",
            // Consumer Subjects
            "iphone", "macbook", "ipad", "monitor", "keyboard", "mouse", "headphones", "earbuds", "speaker", "camera", 
            "smartwatch", "backpack", "shoes", "sneakers", "tshirt", "shirt", "jacket", "wallet", "bag", "charger",
            "pizza", "coffee", "recipe", "flight", "hotel", "book", "course", "job", "career", "guitar",
            // Suffixes / Context
            "tutorial", "course", "guide", "for beginners", "examples", "interview questions", "download", "online", 
            "price", "reviews", "features", "comparison", "alternatives", "best practices", "setup", "error", 
            "documentation", "cheat sheet", "template", "near me", "in action", "basics", "advanced", "v15", "pro"
        );

        // Generate unique query combinations deterministically
        Set<String> uniqueQueries = new HashSet<>();
        Random random = new Random(42); // Seed for reproducibility

        // 1. Generate core combinations (2-4 words)
        while (uniqueQueries.size() < 105000) {
            int numWords = 2 + random.nextInt(3); // 2, 3, or 4 words
            List<String> words = new ArrayList<>();
            for (int i = 0; i < numWords; i++) {
                words.add(vocabulary.get(random.nextInt(vocabulary.size())));
            }
            
            // Clean up duplicates in the same query
            LinkedHashSet<String> deDuped = new LinkedHashSet<>(words);
            String query = String.join(" ", deDuped);
            uniqueQueries.add(query);
        }

        List<String> queryList = new ArrayList<>(uniqueQueries);
        // Shuffle to distribute query patterns randomly
        Collections.shuffle(queryList, random);

        // 2. Assign counts following a Zipfian distribution
        // Zipf's Law: count = C / (rank ^ s), where s is close to 1.0 (we use 0.7 to give a nice realistic curve)
        // High count queries: "iphone", "java", etc.
        double cConstant = 100000.0;
        double exponent = 0.7;

        List<Object[]> batchArgs = new ArrayList<>();
        for (int i = 0; i < queryList.size(); i++) {
            String query = queryList.get(i);
            long qCount = Math.max(1, Math.round(cConstant / Math.pow(i + 1, exponent)));
            batchArgs.add(new Object[]{query, qCount});
        }

        // 3. Batch insert using JDBC (very fast)
        logger.info("Batch inserting 105,000 queries into H2 database...");
        int batchSize = 2000;
        for (int i = 0; i < batchArgs.size(); i += batchSize) {
            List<Object[]> subList = batchArgs.subList(i, Math.min(i + batchSize, batchArgs.size()));
            jdbcTemplate.batchUpdate(
                "INSERT INTO query_counts (query, count) VALUES (?, ?)", 
                subList
            );
        }

        long endTime = System.currentTimeMillis();
        logger.info("Database successfully seeded in {} ms.", (endTime - startTime));
    }
}
