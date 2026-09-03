package com.gihansa.controlplane.configuration;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import tools.jackson.databind.JsonNode;

public final class ConfigurationModels {
    private ConfigurationModels() {}

    public enum Status { DRAFT, PUBLISHED, RETIRED }

    public record ConfigurationVersion(
            UUID id, Long version, Status status, JsonNode document, String checksum,
            String createdBy, Instant createdAt, Instant publishedAt) {}

    public record CreateDraftRequest(UUID sourceVersionId, JsonNode document) {}
    public record UpdateDraftRequest(JsonNode document) {}
    public record ValidationResult(boolean valid, List<String> errors) {}
    public record SnapshotEnvelope(long version, String checksum, Instant issuedAt, JsonNode configuration) {}
}
