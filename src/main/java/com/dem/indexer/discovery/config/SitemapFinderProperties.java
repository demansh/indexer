package com.dem.indexer.discovery.config;

import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.util.unit.DataSize;

@ConfigurationProperties("indexer.discovery")
public record SitemapFinderProperties(
        @DefaultValue({
            "/sitemap.xml",
            "/sitemap_index.xml",
            "/sitemap-index.xml",
            "/sitemap.xml.gz",
            "/wp-sitemap.xml",
            "/sitemap.txt"
        })
        List<String> sitemapPaths,

        @DefaultValue("64KB") DataSize validationReadLimit,
        @DefaultValue("20") int maxCandidates) {

    private static final long MAX_VALIDATION_READ_LIMIT_BYTES = 16L * 1024 * 1024;

    public SitemapFinderProperties {
        sitemapPaths = List.copyOf(sitemapPaths);
        sitemapPaths.forEach(path -> {
            if (path.isBlank() || !path.startsWith("/")) {
                throw new IllegalArgumentException("indexer.discovery.sitemap-paths must start with /: " + path);
            }
        });
        if (validationReadLimit == null
                || validationReadLimit.toBytes() <= 0
                || validationReadLimit.toBytes() > MAX_VALIDATION_READ_LIMIT_BYTES) {
            throw new IllegalArgumentException(
                    "indexer.discovery.validation-read-limit must be in (0, 16MB]: " + validationReadLimit);
        }
        if (maxCandidates <= 0) {
            throw new IllegalArgumentException("indexer.discovery.max-candidates must be positive: " + maxCandidates);
        }
    }

    public int validationReadLimitBytes() {
        return (int) validationReadLimit.toBytes();
    }
}
