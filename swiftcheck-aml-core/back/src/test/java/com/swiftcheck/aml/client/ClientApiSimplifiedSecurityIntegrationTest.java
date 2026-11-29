package com.swiftcheck.aml.client;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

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

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpServer;
import com.swiftcheck.aml.client.admin.ClientApplicationAdminService;
import com.swiftcheck.aml.client.security.ClientSecurityConfig;
import com.swiftcheck.aml.security.KeycloakJwtAuthenticationConverter;
import com.swiftcheck.aml.security.SecurityConfig;

/**
 * Mode simplifié ({@code client.api.audience} et {@code client.api.role} vides) : un jeton client_credentials tel que
 * Keycloak l'émet pour un client sans rôle ni mapper ({@code aud = account}) est accepté s'il est signé par le realm ;
 * les droits sont ensuite décidés par le service (application enregistrée, active, dataset accordé).
 */
@WebMvcTest(controllers = ClientVerificationController.class)
@Import({SecurityConfig.class, KeycloakJwtAuthenticationConverter.class, ClientSecurityConfig.class})
class ClientApiSimplifiedSecurityIntegrationTest {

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
        registry.add("client.api.audience", () -> "");
        registry.add("client.api.role", () -> "");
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

    private static String token(RSAKey key, String issuer) throws Exception {
        JWTClaimsSet claims = new JWTClaimsSet.Builder()
                .issuer(issuer)
                .subject("service-account-avo-maitrise-igri")
                .audience(List.of("account"))
                .claim("azp", "avo-maitrise-igri")
                .claim("resource_access", Map.of("account", Map.of("roles", List.of("view-profile"))))
                .issueTime(new Date())
                .expirationTime(new Date(System.currentTimeMillis() + 300_000))
                .build();
        SignedJWT jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(key.getKeyID()).build(), claims);
        jwt.sign(new RSASSASigner(key));
        return jwt.serialize();
    }

    private org.springframework.test.web.servlet.ResultActions call(String bearer) throws Exception {
        var request = post("/api/client/v1/verification").contentType(MediaType.APPLICATION_JSON)
                .content("{\"dataset\":\"default\",\"schema\":\"Person\",\"properties\":{\"name\":[\"Jean Dupont\"]}}");
        if (bearer != null) {
            request.header("Authorization", "Bearer " + bearer);
        }
        return mvc.perform(request);
    }

    @Test
    void jetonSansAudienceNiRoleAccepteEtTransmisAvecLAzp() throws Exception {
        when(verificationService.verify(eq("avo-maitrise-igri"), any()))
                .thenReturn(new ClientVerificationService.Result("rid", 200, Map.of("requestId", "rid")));

        call(token(KEY, ISSUER)).andExpect(status().isOk());
    }

    @Test
    void sansJetonOuJetonEtranger401() throws Exception {
        call(null).andExpect(status().isUnauthorized());
        call(token(OTHER_KEY, ISSUER)).andExpect(status().isUnauthorized());
        call(token(KEY, "http://autre.test/realms/x")).andExpect(status().isUnauthorized());
        verify(verificationService, never()).verify(any(), any());
    }
}
