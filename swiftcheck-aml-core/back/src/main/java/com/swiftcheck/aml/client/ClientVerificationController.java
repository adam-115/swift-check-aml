package com.swiftcheck.aml.client;

import com.swiftcheck.aml.client.dto.ClientVerificationRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * API des applications clientes (avo-maitrise et autres), protégée par
 * {@link com.swiftcheck.aml.client.security.ClientSecurityConfig} : jeton Keycloak client_credentials,
 * audience {@code client.api.audience}, rôle {@code client.api.role}.
 * <pre>
 * POST /api/client/v1/verification   vérifie un sujet dans un dataset accordé à l'application
 * GET  /api/client/v1/entities/{id}  une fiche Yente, si l'un de ses datasets est accordé
 * GET  /api/client/v1/health         application reconnue (403 sinon) et état du moteur (UP / DOWN), datasets accordés
 * </pre>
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
        return toResponse(service.verify(authentication.getName(), request));
    }

    @GetMapping("/entities/{entityId}")
    public ResponseEntity<Object> entity(Authentication authentication, @PathVariable String entityId) {
        return toResponse(service.entity(authentication.getName(), entityId));
    }

    @GetMapping("/health")
    public ResponseEntity<Object> health(Authentication authentication) {
        return toResponse(service.health(authentication.getName()));
    }

    private static ResponseEntity<Object> toResponse(ClientVerificationService.Result result) {
        ResponseEntity.BodyBuilder builder = ResponseEntity.status(result.status());
        if (result.requestId() != null) {
            builder.header(REQUEST_ID_HEADER, result.requestId());
        }
        return builder.body(result.body());
    }
}
