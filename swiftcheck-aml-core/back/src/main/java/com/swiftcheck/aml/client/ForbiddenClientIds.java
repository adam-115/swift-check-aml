package com.swiftcheck.aml.client;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.Arrays;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Clients Keycloak qui ne peuvent jamais être des applications clientes ({@code client.api.forbidden-client-ids},
 * {@code swiftcheck-frontend} par défaut). En mode simplifié, seul l'enregistrement dans « Applications clientes »
 * autorise un jeton : si le front y figurait, n'importe quel utilisateur connecté pourrait appeler l'API client avec
 * son propre jeton. Ces identifiants sont donc refusés à l'enregistrement et à l'appel.
 */
@Component
public class ForbiddenClientIds {

    private final Set<String> ids;

    public ForbiddenClientIds(@Value("${client.api.forbidden-client-ids:swiftcheck-frontend}") String ids) {
        this.ids = Arrays.stream(ids == null ? new String[0] : ids.split(","))
                .map(s -> s.trim().toLowerCase(Locale.ROOT))
                .filter(s -> !s.isEmpty())
                .collect(Collectors.toUnmodifiableSet());
    }

    public boolean contains(String keycloakClientId) {
        return keycloakClientId != null && ids.contains(keycloakClientId.trim().toLowerCase(Locale.ROOT));
    }
}
