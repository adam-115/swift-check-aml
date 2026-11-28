package com.swiftcheck.aml.client;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Date;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpServer;
import com.swiftcheck.aml.client.admin.ClientApplicationAdminController;
import com.swiftcheck.aml.client.admin.ClientApplicationAdminService;
import com.swiftcheck.aml.client.dto.ClientVerificationRequest;
import com.swiftcheck.aml.client.dto.ClientVerificationResponse;
import com.swiftcheck.aml.client.security.ClientSecurityConfig;
import com.swiftcheck.aml.security.KeycloakJwtAuthenticationConverter;
import com.swiftcheck.aml.security.SecurityConfig;

/**
 * Les deux chaînes de sécurité ensemble, avec de vrais jetons RS256 signés et un faux serveur de clés Keycloak :
 * l'API client n'accepte que l'audience et le rôle attendus, et un jeton d'application n'ouvre pas le reste de l'API.
 */
@WebMvcTest(controllers = {ClientVerificationController.class, ClientApplicationAdminController.class})
@Import({SecurityConfig.class, KeycloakJwtAuthenticationConverter.class, ClientSecurityConfig.class})
class ClientApiSecurityIntegrationTest {

    private static final String ISSUER = "http://keycloak.test/realms/swift-check-test";
    private static final RSAKey KEY;
    private static final RSAKey OTHER_KEY;
    private static final HttpServer JWKS;

    static {
        try {
            KEY = new RSAKeyGenerator(2048).keyID("k1").generate();
            OTHER_KEY = new RSAKeyGenerator(2048).keyID("k1").generate();
            JWKS = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            byte[] body = new JWKSet(KEY.toPublicJWK()).toString().getBytes(StandardCharsets.UTF_8);
            JWKS.createContext("/certs", ex -> {
                ex.getResponseHeaders().add("Content-Type", "application/json");
                ex.sendResponseHeaders(200, body.length);
                try (OutputStream out = ex.getResponseBody()) {
                    out.write(body);
                }
            });
            JWKS.start();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.security.oauth2.resourceserver.jwt.issuer-uri", () -> ISSUER);
        registry.add("spring.security.oauth2.resourceserver.jwt.jwk-set-uri",
                () -> "http://127.0.0.1:" + JWKS.getAddress().getPort() + "/certs");
        registry.add("client.api.audience", () -> "swiftcheck-client-api");
        registry.add("client.api.role", () -> "aml-client");
    }

    @AfterAll
    static void stopJwks() {
        JWKS.stop(0);
    }

    @Autowired
    private MockMvc mvc;

    @MockBean
    private ClientVerificationService verificationService;

    @MockBean
    private ClientApplicationAdminService adminService;

    private final ObjectMapper mapper = new ObjectMapper();

    private static String token(RSAKey key, String issuer, List<String> aud, String azp, Map<String, Object> resourceAccess,
                                Map<String, Object> realmAccess) throws Exception {
        JWTClaimsSet.Builder claims = new JWTClaimsSet.Builder()
                .issuer(issuer)
                .subject("service-account-" + azp)
                .audience(aud)
                .claim("azp", azp)
                .issueTime(new Date())
                .expirationTime(new Date(System.currentTimeMillis() + 300_000));
        if (resourceAccess != null) {
            claims.claim("resource_access", resourceAccess);
        }
        if (realmAccess != null) {
            claims.claim("realm_access", realmAccess);
        }
        SignedJWT jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(key.getKeyID()).build(), claims.build());
        jwt.sign(new RSASSASigner(key));
        return jwt.serialize();
    }

    /** Jeton d'application avo-maitrise tel que Keycloak l'émet : audience et rôle sur le client ressource. */
    private static String applicationToken() throws Exception {
        return token(KEY, ISSUER, List.of("swiftcheck-client-api", "account"), "avo-maitrise-cabinet-x",
                Map.of("swiftcheck-client-api", Map.of("roles", List.of("aml-client"))), null);
    }

    private String body() throws Exception {
        return mapper.writeValueAsString(new ClientVerificationRequest("default", "Person",
                Map.of("name", List.of("Jean Dupont")), "DOSSIER-1", null));
    }

    private org.springframework.test.web.servlet.ResultActions callVerification(String bearer) throws Exception {
        var request = post("/api/client/v1/verification").contentType(MediaType.APPLICATION_JSON).content(body());
        if (bearer != null) {
            request.header("Authorization", "Bearer " + bearer);
        }
        return mvc.perform(request);
    }

    @Test
    void jetonValideAppelleLeServiceAvecLAzp() throws Exception {
        when(verificationService.verify(eq("avo-maitrise-cabinet-x"), any())).thenReturn(
                new ClientVerificationService.Result("rid-1", 200,
                        new ClientVerificationResponse("rid-1", null, "default", mapper.readTree("{\"results\":[]}"))));

        callVerification(applicationToken())
                .andExpect(status().isOk())
                .andExpect(header().string("X-Request-Id", "rid-1"))
                .andExpect(jsonPath("$.requestId").value("rid-1"))
                .andExpect(jsonPath("$.yente.results").isArray());
    }

    @Test
    void sansJeton401() throws Exception {
        callVerification(null).andExpect(status().isUnauthorized());
        verify(verificationService, never()).verify(any(), any());
    }

    @Test
    void mauvaiseAudience401() throws Exception {
        String t = token(KEY, ISSUER, List.of("swiftcheck-frontend", "account"), "swiftcheck-frontend",
                Map.of("swiftcheck-client-api", Map.of("roles", List.of("aml-client"))), null);
        callVerification(t).andExpect(status().isUnauthorized());
    }

    @Test
    void mauvaisEmetteur401() throws Exception {
        String t = token(KEY, "http://autre.test/realms/x", List.of("swiftcheck-client-api"), "avo-x",
                Map.of("swiftcheck-client-api", Map.of("roles", List.of("aml-client"))), null);
        callVerification(t).andExpect(status().isUnauthorized());
    }

    @Test
    void signatureInconnue401() throws Exception {
        String t = token(OTHER_KEY, ISSUER, List.of("swiftcheck-client-api"), "avo-x",
                Map.of("swiftcheck-client-api", Map.of("roles", List.of("aml-client"))), null);
        callVerification(t).andExpect(status().isUnauthorized());
    }

    @Test
    void roleAbsentOuSurUnAutreClient403() throws Exception {
        String sansRole = token(KEY, ISSUER, List.of("swiftcheck-client-api"), "avo-x", Map.of(), null);
        callVerification(sansRole).andExpect(status().isForbidden());

        String roleAilleurs = token(KEY, ISSUER, List.of("swiftcheck-client-api"), "avo-x",
                Map.of("account", Map.of("roles", List.of("aml-client"))),
                Map.of("roles", List.of("admin", "aml-client")));
        callVerification(roleAilleurs).andExpect(status().isForbidden());
        verify(verificationService, never()).verify(any(), any());
    }

    @Test
    void jetonDApplicationNOuvrePasLAdministration() throws Exception {
        mvc.perform(get("/api/config/client-applications").header("Authorization", "Bearer " + applicationToken()))
                .andExpect(status().isForbidden());
    }

    @Test
    void administrateurGereLesApplications() throws Exception {
        when(adminService.list()).thenReturn(List.of());
        String admin = token(KEY, ISSUER, List.of("account"), "swiftcheck-frontend", null,
                Map.of("roles", List.of("admin")));
        mvc.perform(get("/api/config/client-applications").header("Authorization", "Bearer " + admin))
                .andExpect(status().isOk());
    }
}
