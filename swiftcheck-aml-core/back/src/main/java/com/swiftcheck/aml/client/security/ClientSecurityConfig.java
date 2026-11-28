package com.swiftcheck.aml.client.security;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.web.SecurityFilterChain;

/**
 * Sécurité de l'API des applications clientes ({@code /api/client/**}), évaluée avant la chaîne des utilisateurs
 * ({@link com.swiftcheck.aml.security.SecurityConfig}), qui reste inchangée.
 * <p>
 * Le décodeur est propre à cette chaîne (et n'est pas un bean, pour ne pas remplacer celui que Spring Boot crée pour
 * les utilisateurs) : même émetteur et mêmes clés Keycloak, plus le contrôle de l'audience {@code client.api.audience}.
 * Il faut ensuite le rôle client {@code client.api.role} sur ce même client Keycloak.
 */
@Configuration
public class ClientSecurityConfig {

    public static final String CLIENT_API_PATTERN = "/api/client/**";

    @Value("${spring.security.oauth2.resourceserver.jwt.issuer-uri}")
    private String issuerUri;

    @Value("${spring.security.oauth2.resourceserver.jwt.jwk-set-uri}")
    private String jwkSetUri;

    @Value("${client.api.audience:swiftcheck-client-api}")
    private String audience;

    @Value("${client.api.role:aml-client}")
    private String role;

    @Bean
    @Order(1)
    public SecurityFilterChain clientApiSecurityFilterChain(HttpSecurity http) throws Exception {
        String authority = ClientJwtAuthenticationConverter.authorityOf(role);
        http
            .securityMatcher(CLIENT_API_PATTERN)
            .csrf(AbstractHttpConfigurer::disable)
            // Appels de serveur à serveur : pas de CORS, pas de session
            .cors(AbstractHttpConfigurer::disable)
            .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .authorizeHttpRequests(auth -> auth.anyRequest().hasAuthority(authority))
            .oauth2ResourceServer(oauth2 -> oauth2
                .jwt(jwt -> jwt
                    .decoder(clientJwtDecoder())
                    .jwtAuthenticationConverter(new ClientJwtAuthenticationConverter(audience))));
        return http.build();
    }

    private JwtDecoder clientJwtDecoder() {
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withJwkSetUri(jwkSetUri).build();
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(
                JwtValidators.createDefaultWithIssuer(issuerUri),
                new AudienceValidator(audience)));
        return decoder;
    }
}
