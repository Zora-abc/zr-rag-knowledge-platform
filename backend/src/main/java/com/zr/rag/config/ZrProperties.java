package com.zr.rag.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Data
@Component
@ConfigurationProperties(prefix = "zr.rag")
public class ZrProperties {
    private String uploadDir = "./uploads";
    private Embedding embedding = new Embedding();
    private Llm llm = new Llm();
    private Retrieval retrieval = new Retrieval();

    @Data
    public static class Embedding {
        private String provider = "local";
        private String model = "hash-1024";
        private String baseUrl;
        private String apiKey;
        private int dimension = 1024;
    }

    @Data
    public static class Llm {
        private String provider = "local";
        private String baseUrl;
        private String model;
        private String apiKey;
    }

    @Data
    public static class Retrieval {
        private int vectorTopK = 20;
        private int bm25TopK = 20;
        private int rrfK = 60;
        private int rerankTopK = 4;
        private double refuseThreshold = 0.12;
        private double vectorFloor = 0.16;
        private double bm25Floor = 3.0;
        private double coverageFloor = 0.20;
        private int chunkMaxChars = 900;
        private int chunkOverlap = 120;
    }
}
