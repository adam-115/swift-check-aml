package com.swiftcheck.aml.client;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.ConnectException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpConnectTimeoutException;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;

/**
 * Seul point de contact de l'API client avec Yente : {@code POST /match/{dataset}} (une requête à la fois),
 * {@code GET /entities/{id}} et {@code GET /readyz}. Aucun autre appel de Yente n'est atteignable depuis l'API client
 * (ni {@code /updatez}, ni l'administration).
 */
@Component
public class YenteMatchGateway {

    /** Nom de la requête dans le corps {@code queries} envoyé à Yente (et dans {@code responses} de sa réponse). */
    public static final String QUERY_KEY = "q";

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final HttpClient httpClient;
    private final String yenteUrl;
    private final Duration timeout;

    public YenteMatchGateway(@Value("${YENTE_URL:http://localhost:8000}") String yenteUrl,
                             @Value("${client.api.yente-timeout-ms:15000}") long timeoutMs) {
        this.yenteUrl = yenteUrl.endsWith("/") ? yenteUrl.substring(0, yenteUrl.length() - 1) : yenteUrl;
        this.timeout = Duration.ofMillis(timeoutMs);
        this.httpClient = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(timeout)
                // /entities/{id} redirige (308) un identifiant fusionné vers l'identifiant canonique
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build();
    }

    /**
     * {@code GET /entities/{id}} : une fiche Yente.
     *
     * @param entityId déjà validé par l'appelant (lettres, chiffres, {@code .}, {@code _} et {@code -} seulement)
     */
    public YenteResponse entity(String entityId) throws YenteUnavailableException, YenteTimeoutException {
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(yenteUrl + "/entities/" + URLEncoder.encode(entityId, StandardCharsets.UTF_8)))
                .timeout(timeout)
                .header("Accept", "application/json")
                .GET()
                .build();
        return send(request);
    }

    /** {@code GET /readyz} : Yente répond et ses index sont prêts. */
    public boolean ready() {
        try {
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(yenteUrl + "/readyz"))
                    .timeout(timeout)
                    .GET()
                    .build();
            return send(request).status() == 200;
        } catch (YenteUnavailableException | YenteTimeoutException e) {
            return false;
        }
    }

    /** Réponse brute de Yente : statut HTTP et corps. */
    public record YenteResponse(int status, String body) {
    }

    /** Yente n'est pas joignable (connexion refusée, hôte inconnu, connexion coupée). */
    public static class YenteUnavailableException extends Exception {
        public YenteUnavailableException(String message, Throwable cause) {
            super(message, cause);
        }
    }

    /** Yente n'a pas répondu dans le délai {@code client.api.yente-timeout-ms}. */
    public static class YenteTimeoutException extends Exception {
        public YenteTimeoutException(String message, Throwable cause) {
            super(message, cause);
        }
    }

    /**
     * @param dataset déjà validé par l'appelant (lettres, chiffres, {@code _} et {@code -} seulement)
     */
    public YenteResponse match(String dataset, String schema, Map<String, List<String>> properties,
                               double threshold, int limit)
            throws YenteUnavailableException, YenteTimeoutException {
        String body = buildBody(schema, properties);
        String url = yenteUrl + "/match/" + URLEncoder.encode(dataset, StandardCharsets.UTF_8)
                + "?threshold=" + threshold + "&cutoff=" + threshold + "&limit=" + limit;
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(url))
                .timeout(timeout)
                .header("Content-Type", "application/json")
                .header("Accept", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                .build();
        return send(request);
    }

    private YenteResponse send(HttpRequest request) throws YenteUnavailableException, YenteTimeoutException {
        try {
            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            return new YenteResponse(response.statusCode(), response.body());
        } catch (HttpConnectTimeoutException e) {
            throw new YenteUnavailableException("Connexion à Yente impossible dans le délai", e);
        } catch (HttpTimeoutException e) {
            throw new YenteTimeoutException("Yente n'a pas répondu en " + timeout.toMillis() + " ms", e);
        } catch (ConnectException e) {
            throw new YenteUnavailableException("Yente injoignable", e);
        } catch (IOException e) {
            throw new YenteUnavailableException("Échange avec Yente interrompu : " + e.getMessage(), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new YenteUnavailableException("Appel à Yente interrompu", e);
        }
    }

    private String buildBody(String schema, Map<String, List<String>> properties) {
        ObjectNode root = objectMapper.createObjectNode();
        ObjectNode query = root.putObject("queries").putObject(QUERY_KEY);
        query.put("schema", schema);
        query.set("properties", objectMapper.valueToTree(properties));
        try {
            return objectMapper.writeValueAsString(root);
        } catch (IOException e) {
            throw new IllegalStateException("Corps de requête Yente impossible à écrire", e);
        }
    }
}
