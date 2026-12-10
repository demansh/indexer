package com.dem.indexer.discovery.service.impl;

import com.dem.indexer.db.repo.IndexPlanRepository;
import com.dem.indexer.discovery.config.DiscoveryProperties;
import com.dem.indexer.discovery.model.LoadSummary;
import com.dem.indexer.discovery.service.interfaces.IndexPlanLoadService;
import com.dem.indexer.role.ConditionalOnDiscoveryRole;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnDiscoveryRole
public class DefaultIndexPlanLoadService implements IndexPlanLoadService {

    private static final Logger log = LoggerFactory.getLogger(DefaultIndexPlanLoadService.class);

    private final IndexPlanRepository repository;
    private final DiscoveryProperties properties;

    public DefaultIndexPlanLoadService(IndexPlanRepository repository, DiscoveryProperties properties) {
        this.repository = repository;
        this.properties = properties;
    }

    @Override
    public LoadSummary load() {
        Resource inputFile = Optional.ofNullable(properties.inputFile())
                .orElseThrow(() -> new IllegalStateException("indexer.discovery.input-file is not set"));
        log.info("Loading index plan from {}", inputFile.getDescription());
        LoadSummary summary = loadFrom(inputFile);
        log.info(
                "Loaded index plan from {}: read {} lines, inserted {} rows",
                inputFile.getDescription(),
                summary.readLines(),
                summary.insertedRows());
        return summary;
    }

    private LoadSummary loadFrom(Resource inputFile) {
        int batchSize = properties.loadBatchSize();
        Set<String> batch = new LinkedHashSet<>(batchSize);
        long readLines = 0;
        long insertedRows = 0;
        try (BufferedReader reader =
                new BufferedReader(new InputStreamReader(inputFile.getInputStream(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                readLines++;
                normalize(line).ifPresent(batch::add);
                if (batch.size() >= batchSize) {
                    insertedRows += flush(batch);
                }
            }
            insertedRows += flush(batch);
        } catch (IOException e) {
            throw new UncheckedIOException("Failed to read index plan input file " + inputFile.getDescription(), e);
        }
        return new LoadSummary(readLines, insertedRows);
    }

    private int flush(Set<String> batch) {
        int insertedRows = repository.insertDomains(batch);
        batch.clear();
        return insertedRows;
    }

    private static Optional<String> normalize(String line) {
        String domain = line.strip().toLowerCase(Locale.ROOT);
        return domain.isEmpty() ? Optional.empty() : Optional.of(domain);
    }
}
