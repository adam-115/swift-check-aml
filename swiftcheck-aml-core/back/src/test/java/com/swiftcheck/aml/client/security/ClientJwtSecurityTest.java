package com.swiftcheck.aml.client.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Test;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;

/** Lecture du jeton d'une application cliente : audience, identifiant du client, rôles. */
class ClientJwtSecurityTest {

    private static Jwt jwt(List<String> aud, Map<String, Object> resourceAccess, String azp) {
        Jwt.Builder builder = Jwt.withTokenValue("t")
                .header("alg", "RS256")
                .subject("service-account-uuid")
                .issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(300))
                .audience(aud)
                .claim("resource_access", resourceAccess);
        if (azp != null) {
            builder.claim("azp", azp);
        }
        return builder.build();
    }

    private static Set<String> authorities(Jwt jwt) {
        return new ClientJwtAuthenticationConverter("swiftcheck-client-api").convert(jwt).getAuthorities().stream()
                .map(GrantedAuthority::getAuthority).collect(Collectors.toSet());
    }

    @Test
    void audienceExigee() {
        AudienceValidator validator = new AudienceValidator("swiftcheck-client-api");
        assertFalse(validator.validate(jwt(List.of("swiftcheck-client-api", "account"), Map.of(), "a")).hasErrors());
        assertTrue(validator.validate(jwt(List.of("account"), Map.of(), "a")).hasErrors());
    }

    @Test
    void rolesLusSeulementSurLeClientRessource() {
        Jwt token = jwt(List.of("swiftcheck-client-api"), Map.of(
                "swiftcheck-client-api", Map.of("roles", List.of("aml-client")),
                "swiftcheck-frontend", Map.of("roles", List.of("admin"))), "avo-x");

        assertEquals(Set.of("ROLE_AML_CLIENT"), authorities(token));
    }

    @Test
    void sansRoleSurLeClientRessourceAucuneAutorite() {
        Jwt token = jwt(List.of("swiftcheck-client-api"), Map.of(
                "account", Map.of("roles", List.of("aml-client"))), "avo-x");

        assertTrue(authorities(token).isEmpty());
    }

    @Test
    void nomDeLAuthentificationEstLAzp() {
        Jwt token = jwt(List.of("swiftcheck-client-api"), Map.of(), "avo-maitrise-cabinet-x");
        assertEquals("avo-maitrise-cabinet-x",
                new ClientJwtAuthenticationConverter("swiftcheck-client-api").convert(token).getName());

        Jwt sansAzp = jwt(List.of("swiftcheck-client-api"), Map.of(), null);
        assertEquals("service-account-uuid", ClientJwtAuthenticationConverter.clientIdOf(sansAzp));
    }

    @Test
    void modeSimplifieAucunRoleLu() {
        Jwt token = jwt(List.of("account"), Map.of(
                "swiftcheck-client-api", Map.of("roles", List.of("aml-client"))), "avo-maitrise-igri");
        var auth = new ClientJwtAuthenticationConverter("").convert(token);

        assertTrue(auth.getAuthorities().isEmpty());
        assertEquals("avo-maitrise-igri", auth.getName());
    }

    @Test
    void nomDuRoleVersAutorite() {
        assertEquals("ROLE_AML_CLIENT", ClientJwtAuthenticationConverter.authorityOf("aml-client"));
    }
}
