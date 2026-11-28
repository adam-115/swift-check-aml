package com.swiftcheck.aml.client.admin;

import com.swiftcheck.aml.entities.ClientApplicationStatus;
import com.swiftcheck.aml.entities.ClientCallOutcome;

import java.time.LocalDateTime;
import java.util.List;

/** Objets d'échange de l'administration des applications clientes ({@code /api/config/client-applications}). */
public final class ClientApplicationAdminDTOs {

    private ClientApplicationAdminDTOs() {
    }

    public record ClientApplicationView(Long id, String keycloakClientId, String name, ClientApplicationStatus status,
                                        List<String> datasets, LocalDateTime createdAt, LocalDateTime updatedAt) {
    }

    /** Création : {@code status} vaut ACTIVE s'il est absent ; {@code datasets} est facultatif. */
    public record CreateClientApplication(String keycloakClientId, String name, ClientApplicationStatus status,
                                          List<String> datasets) {
    }

    /** Modification : les champs absents ne changent pas. */
    public record UpdateClientApplication(String name, ClientApplicationStatus status) {
    }

    public record GrantDataset(String dataset) {
    }

    public record ClientHistoryView(Long id, String requestId, LocalDateTime calledAt, String dataset, String schemaName,
                                    String externalReference, int httpStatus, ClientCallOutcome outcome,
                                    Integer resultCount, Double topScore, Long durationMs, String errorMessage,
                                    String requestJson, String responseJson, LocalDateTime anonymizedAt) {
    }
}
