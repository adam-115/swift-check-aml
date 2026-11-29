package com.swiftcheck.aml.client.security;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.web.SecurityFilterChain;

/**
 * Sécurité de l'API des applications clientes ({@code /api/client/**}), évaluée avant la chaîne des utilisateurs
 * ({@link com.swiftcheck.aml.security.SecurityConfig}), qui reste inchangée.
 * <p>
 * Mode simplifié (par défaut, {@code client.api.audience} et {@code client.api.role} vides) : Keycloak prouve
 * seulement l'identité de l'application (jeton signé par le realm {@code issuer-uri}, claim {@code azp}) ; ses droits
 * sont décidés par SwiftCheck (écran « Applications clientes » : application enregistrée, active, datasets accordés).
 * Un seul client Keycloak par application suffit.
 * <p>
 * Double sécurité (facultative) : renseigner {@code client.api.audience} exige ce client dans {@code aud} ; renseigner
 * {@code client.api.role} exige ce rôle client sur {@code resource_access[<audience>]}.
 * <p>
 * Le décodeur est propre à cette chaîne (et n'est pas un bean, pour ne pas remplacer celui que Spring Boot crée pour
 * les utilisateurs).
 */
@Configuration
public class ClientSecurityConfig {

    public static final String CLIENT_API_PATTERN = "/api/client/**";

    @Value("${spring.security.oauth2.resourceserver.jwt.issuer-uri}")
    private String issuerUri;

    @Value("${spring.security.oauth2.resourceserver.jwt.jwk-set-uri}")
    private String jwkSetUri;

    @Value("${client.api.audience:}")
    private String audience;

    @Value("${client.api.role:}")
    private String role;

    @Bean
    @Order(1)
    public SecurityFilterChain clientApiSecurityFilterChain(HttpSecurity http) throws Exception {
        boolean requireRole = role != null && !role.isBlank();
        http
            .securityMatcher(CLIENT_API_PATTERN)
            .csrf(AbstractHttpConfigurer::disable)
            // Appels de serveur à serveur : pas de CORS, pas de session
            .cors(AbstractHttpConfigurer::disable)
            .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .authorizeHttpRequests(auth -> {
                if (requireRole) {
                    auth.anyRequest().hasAuthority(ClientJwtAuthenticationConverter.authorityOf(role));
                } else {
                    auth.anyRequest().authenticated();
                }
            })
            .oauth2ResourceServer(oauth2 -> oauth2
                .jwt(jwt -> jwt
                    .decoder(clientJwtDecoder())
                    .jwtAuthenticationConverter(new ClientJwtAuthenticationConverter(audience))));
        return http.build();
    }

    private JwtDecoder clientJwtDecoder() {
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withJwkSetUri(jwkSetUri).build();
        OAuth2TokenValidator<Jwt> issuer = JwtValidators.createDefaultWithIssuer(issuerUri);
        decoder.setJwtValidator(audience == null || audience.isBlank()
                ? issuer
                : new DelegatingOAuth2TokenValidator<>(issuer, new AudienceValidator(audience)));
        return decoder;
    }
}
