package com.swiftcheck.aml.client.dto;

/** Erreur renvoyée à une application cliente ; {@code error} est un code stable, {@code message} une explication. */
public record ClientApiError(String requestId, String error, String message) {
}
