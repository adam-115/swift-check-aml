package com.swiftcheck.aml.client.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;
import java.util.Map;

/**
 * Requête d'une application cliente : le sujet à vérifier, au format FollowTheMoney de Yente.
 * <pre>
 * { "dataset": "default", "schema": "Person",
 *   "properties": { "name": ["Jean Dupont"], "birthDate": ["1970-01-01"] },
 *   "externalReference": "DOSSIER-2026-001", "limit": 10 }
 * </pre>
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class ClientVerificationRequest {
    /** Dataset (ou collection) Yente à interroger ; doit être accordé à l'application. */
    private String dataset;
    /** Schéma FtM du sujet : Person, Company, Organization, LegalEntity… */
    private String schema;
    /** Propriétés FtM du sujet. */
    private Map<String, List<String>> properties;
    /** Référence du dossier côté application cliente (facultative), conservée dans l'historique. */
    private String externalReference;
    /** Nombre maximal de résultats (1 à 50, 10 par défaut). */
    private Integer limit;
    /**
     * Score minimal des résultats renvoyés, de {@code client.api.min-threshold} (0,5 par défaut) à 1 ; facultatif,
     * {@code client.api.match-threshold} (0,7) par défaut. Placé à la fin pour garder le constructeur existant.
     */
    private Double threshold;

    public ClientVerificationRequest(String dataset, String schema, Map<String, List<String>> properties,
                                     String externalReference, Integer limit) {
        this(dataset, schema, properties, externalReference, limit, null);
    }
}
