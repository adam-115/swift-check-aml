package com.swiftcheck.aml.client.security;

import org.springframework.core.convert.converter.Converter;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Jeton d'une application cliente (client_credentials Keycloak).
 * <ul>
 *   <li>Le nom de l'authentification est l'identifiant du client Keycloak : claim {@code azp}, sinon {@code client_id},
 *       sinon {@code sub}. C'est la clé de {@code client_application.keycloak_client_id}.</li>
 *   <li>Les rôles sont lus <b>uniquement</b> dans {@code resource_access[<resourceClientId>].roles}, contrairement au
 *       convertisseur des utilisateurs qui aplatit les rôles de tous les clients : un rôle « admin » créé sur un autre
 *       client ne donne rien ici. {@code aml-client} devient {@code ROLE_AML_CLIENT}.</li>
 * </ul>
 */
public class ClientJwtAuthenticationConverter implements Converter<Jwt, AbstractAuthenticationToken> {

    private final String resourceClientId;

    public ClientJwtAuthenticationConverter(String resourceClientId) {
        this.resourceClientId = resourceClientId;
    }

    @Override
    public AbstractAuthenticationToken convert(Jwt jwt) {
        return new JwtAuthenticationToken(jwt, extractRoles(jwt), clientIdOf(jwt));
    }

    public static String clientIdOf(Jwt jwt) {
        for (String claim : new String[] {"azp", "client_id", "clientId"}) {
            String value = jwt.getClaimAsString(claim);
            if (value != null && !value.isBlank()) {
                return value;
            }
        }
        return jwt.getSubject();
    }

    /** {@code aml-client} → {@code ROLE_AML_CLIENT}. */
    public static String authorityOf(String role) {
        return "ROLE_" + role.trim().toUpperCase(Locale.ROOT).replace('-', '_');
    }

    @SuppressWarnings("unchecked")
    private Collection<GrantedAuthority> extractRoles(Jwt jwt) {
        Set<GrantedAuthority> authorities = new LinkedHashSet<>();
        Map<String, Object> resourceAccess = jwt.getClaim("resource_access");
        // Mode simplifié (pas de client ressource) : aucun rôle n'est lu, les droits sont décidés par SwiftCheck
        if (resourceAccess == null || resourceClientId == null || resourceClientId.isBlank()) {
            return authorities;
        }
        Object client = resourceAccess.get(resourceClientId);
        if (client instanceof Map<?, ?> clientMap && clientMap.get("roles") instanceof Collection<?> roles) {
            for (Object role : roles) {
                if (role instanceof String name && !name.isBlank()) {
                    authorities.add(new SimpleGrantedAuthority(authorityOf(name)));
                }
            }
        }
        return authorities;
    }
}
