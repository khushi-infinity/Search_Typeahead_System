package com.typeahead;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
public class SearchTypeaheadApplication {
    public static void main(String[]join) {
        SpringApplication.run(SearchTypeaheadApplication.class, join);
    }
}
