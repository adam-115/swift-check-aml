package com.swiftcheck.aml.client;

import com.swiftcheck.aml.client.dto.ClientVerificationRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * API des applications clientes (avo-maitrise et autres), protégée par
 * {@link com.swiftcheck.aml.client.security.ClientSecurityConfig} : jeton Keycloak client_credentials,
 * audience {@code client.api.audience}, rôle {@code client.api.role}.
 * <p>
 * {@code POST /api/client/v1/verification} : vérifie un sujet dans un dataset accordé à l'application.
 * L'identifiant de l'appel est renvoyé dans le corps et dans l'en-tête {@code X-Request-Id}.
 */
@RestController
@RequestMapping("/api/client/v1")
public class ClientVerificationController {

    public static final String REQUEST_ID_HEADER = "X-Request-Id";

    private final ClientVerificationService service;

    public ClientVerificationController(ClientVerificationService service) {
        this.service = service;
    }

    @PostMapping("/verification")
    public ResponseEntity<Object> verify(Authentication authentication,
                                         @RequestBody(required = false) ClientVerificationRequest request) {
        ClientVerificationService.Result result = service.verify(authentication.getName(), request);
        return ResponseEntity.status(result.status())
                .header(REQUEST_ID_HEADER, result.requestId())
                .body(result.body());
    }
}
