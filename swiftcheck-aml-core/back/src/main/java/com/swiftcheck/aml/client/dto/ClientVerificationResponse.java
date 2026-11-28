package com.swiftcheck.aml.client.dto;

import com.fasterxml.jackson.databind.JsonNode;

import java.time.LocalDateTime;

/**
 * Réponse à une application cliente : la réponse de Yente pour la requête ({@code responses.<requête>} de
 * {@code /match}), sans transformation, avec l'identifiant de l'appel à citer en cas de contestation.
 */
public record ClientVerificationResponse(String requestId, LocalDateTime calledAt, String dataset, JsonNode yente) {
}
