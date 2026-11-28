package com.swiftcheck.aml.entities;

/** Statut d'une application cliente : seule une application {@code ACTIVE} peut appeler l'API client. */
public enum ClientApplicationStatus {
    ACTIVE,
    INACTIVE
}
