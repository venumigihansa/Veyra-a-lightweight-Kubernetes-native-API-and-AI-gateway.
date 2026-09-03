package com.gihansa.controlplane.configuration;

import static com.gihansa.controlplane.configuration.ConfigurationModels.*;

import java.time.Instant;
import java.util.UUID;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

@Repository
public final class ConfigurationVersionRepository {
    private final DatabaseClient database;
    private final ObjectMapper json;

    public ConfigurationVersionRepository(DatabaseClient database, ObjectMapper json) {
        this.database = database;
        this.json = json;
    }

    public Mono<Void> createDraft(UUID id, JsonNode document, String actor) {
        return database.sql("""
                INSERT INTO gateway_configuration_versions(id,status,document,created_by)
                VALUES(:id,'DRAFT',CAST(:document AS jsonb),:actor)
                """).bind("id", id).bind("document", document.toString()).bind("actor", actor)
                .fetch().rowsUpdated().then();
    }

    public Mono<Void> updateDraft(UUID id, JsonNode document) {
        return database.sql("""
                UPDATE gateway_configuration_versions SET document=CAST(:document AS jsonb)
                WHERE id=:id AND status='DRAFT'
                """).bind("id", id).bind("document", document.toString()).fetch().rowsUpdated()
                .flatMap(count -> count == 1 ? Mono.empty() : Mono.error(new IllegalStateException("Draft not found")));
    }

    public Mono<Void> publish(UUID id, String checksum) {
        return database.sql("UPDATE gateway_configuration_versions SET status='RETIRED' WHERE status='PUBLISHED'")
                .fetch().rowsUpdated().then(database.sql("""
                        UPDATE gateway_configuration_versions
                        SET status='PUBLISHED',version=nextval('gateway_configuration_version_seq'),
                            checksum=:checksum,published_at=now()
                        WHERE id=:id AND status='DRAFT'
                        """).bind("checksum", checksum).bind("id", id).fetch().rowsUpdated()
                        .flatMap(count -> count == 1 ? Mono.empty() : Mono.error(new IllegalStateException("Draft not found"))));
    }

    public Mono<ConfigurationVersion> find(UUID id) {
        return database.sql("SELECT *,document::text AS document_text FROM gateway_configuration_versions WHERE id=:id")
                .bind("id", id).map((row, metadata) -> map(row)).one();
    }

    public Mono<ConfigurationVersion> active() {
        return database.sql("""
                SELECT *,document::text AS document_text FROM gateway_configuration_versions
                WHERE status='PUBLISHED' ORDER BY version DESC LIMIT 1
                """).map((row, metadata) -> map(row)).one();
    }

    public Flux<ConfigurationVersion> all() {
        return database.sql("""
                SELECT *,document::text AS document_text FROM gateway_configuration_versions
                ORDER BY version DESC NULLS FIRST, created_at DESC
                """).map((row, metadata) -> map(row)).all();
    }

    private ConfigurationVersion map(io.r2dbc.spi.Row row) {
        try {
            return new ConfigurationVersion(row.get("id", UUID.class), row.get("version", Long.class),
                    Status.valueOf(row.get("status", String.class)),
                    json.readTree(row.get("document_text", String.class)), row.get("checksum", String.class),
                    row.get("created_by", String.class), row.get("created_at", Instant.class),
                    row.get("published_at", Instant.class));
        } catch (JacksonException failure) {
            throw new IllegalStateException("Stored gateway configuration is invalid JSON", failure);
        }
    }
}
