package com.swiftcheck.aml.client.dto;

import com.fasterxml.jackson.databind.JsonNode;

import java.time.LocalDateTime;

/** Réponse de {@code GET /api/client/v1/entities/{id}} : la fiche Yente, sans transformation. */
public record ClientEntityResponse(String requestId, LocalDateTime calledAt, JsonNode entity) {
}
