package com.swiftcheck.aml.entities;

/** Issue d'un appel d'une application cliente, enregistrée dans {@code client_history}. */
public enum ClientCallOutcome {
    /** Yente a répondu ; la réponse a été renvoyée au client. */
    SUCCESS,
    /** Requête mal formée (dataset, schema, properties, limit). */
    INVALID_REQUEST,
    /** Application inactive. */
    APPLICATION_INACTIVE,
    /** Dataset non accordé à l'application. */
    DATASET_FORBIDDEN,
    /** Yente a refusé la requête (4xx). */
    YENTE_REJECTED,
    /** Yente a répondu en erreur (5xx). */
    YENTE_ERROR,
    /** Yente injoignable. */
    YENTE_UNAVAILABLE,
    /** Yente n'a pas répondu dans le délai. */
    YENTE_TIMEOUT
}
