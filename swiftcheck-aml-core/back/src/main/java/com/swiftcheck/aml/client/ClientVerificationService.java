package com.swiftcheck.aml.client;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.swiftcheck.aml.client.YenteMatchGateway.YenteResponse;
import com.swiftcheck.aml.client.YenteMatchGateway.YenteTimeoutException;
import com.swiftcheck.aml.client.YenteMatchGateway.YenteUnavailableException;
import com.swiftcheck.aml.client.dto.ClientApiError;
import com.swiftcheck.aml.client.dto.ClientEntityResponse;
import com.swiftcheck.aml.client.dto.ClientVerificationRequest;
import com.swiftcheck.aml.client.dto.ClientVerificationResponse;
import com.swiftcheck.aml.entities.ClientApplication;
import com.swiftcheck.aml.entities.ClientCallOutcome;
import com.swiftcheck.aml.entities.ClientHistory;
import com.swiftcheck.aml.repositories.ClientApplicationRepository;
import com.swiftcheck.aml.repositories.ClientDataRightRepository;
import com.swiftcheck.aml.repositories.ClientHistoryRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Vérification d'un sujet par une application cliente : application active, dataset accordé, appel de Yente,
 * écriture de l'historique. Une panne de Yente n'est jamais rendue comme « aucun résultat » : 502, 503 ou 504.
 */
@Service
@Slf4j
public class ClientVerificationService {

    /** Nom de dataset Yente : il entre dans le chemin de l'URL, rien d'autre n'est accepté. */
    static final Pattern DATASET_PATTERN = Pattern.compile("[A-Za-z0-9_-]{1,100}");
    static final Pattern SCHEMA_PATTERN = Pattern.compile("[A-Za-z]{1,50}");
    static final int DEFAULT_LIMIT = 10;
    static final int MAX_LIMIT = 50;
    static final int MAX_EXTERNAL_REFERENCE = 255;
    private static final int MAX_ERROR_MESSAGE = 1000;

    private final ClientApplicationRepository applicationRepository;
    private final ClientDataRightRepository dataRightRepository;
    private final ClientHistoryRepository historyRepository;
    private final YenteMatchGateway yente;
    private final ObjectMapper objectMapper;
    private final double threshold;
    private final double minThreshold;
    private final ForbiddenClientIds forbiddenClientIds;

    public ClientVerificationService(ClientApplicationRepository applicationRepository,
                                     ClientDataRightRepository dataRightRepository,
                                     ClientHistoryRepository historyRepository,
                                     YenteMatchGateway yente,
                                     ObjectMapper objectMapper,
                                     @Value("${client.api.match-threshold:${SCREENING_MIN_SCORE:0.7}}") double threshold,
                                     @Value("${client.api.min-threshold:0.5}") double minThreshold,
                                     ForbiddenClientIds forbiddenClientIds) {
        this.applicationRepository = applicationRepository;
        this.dataRightRepository = dataRightRepository;
        this.historyRepository = historyRepository;
        this.yente = yente;
        this.objectMapper = objectMapper;
        this.threshold = threshold;
        this.minThreshold = minThreshold;
        this.forbiddenClientIds = forbiddenClientIds;
    }

    /**
     * Application enregistrée pour ce client Keycloak ; jamais pour un client interdit (le front), même enregistré
     * par erreur : son jeton est celui d'un utilisateur, pas d'une application.
     */
    private Optional<ClientApplication> findApplication(String keycloakClientId) {
        if (forbiddenClientIds.contains(keycloakClientId)) {
            return Optional.empty();
        }
        return applicationRepository.findByKeycloakClientId(keycloakClientId);
    }

    /** Résultat à rendre au client : statut HTTP et corps ({@link ClientVerificationResponse} ou {@link ClientApiError}). */
    public record Result(String requestId, int status, Object body) {
    }

    /**
     * @param keycloakClientId identifiant du client Keycloak du jeton ({@code azp})
     */
    public Result verify(String keycloakClientId, ClientVerificationRequest request) {
        String requestId = UUID.randomUUID().toString();
        LocalDateTime calledAt = LocalDateTime.now();
        long start = System.nanoTime();

        Optional<ClientApplication> found = findApplication(keycloakClientId);
        if (found.isEmpty()) {
            // Pas de ligne client_application : rien à quoi rattacher l'historique
            log.warn("API client : application inconnue « {} » (requête {})", keycloakClientId, requestId);
            return error(requestId, HttpStatus.FORBIDDEN, "APPLICATION_UNKNOWN",
                    "Application non enregistrée dans swift-check-aml");
        }
        ClientApplication application = found.get();
        CallRecord call = new CallRecord(requestId, application, calledAt, start, request);

        if (!application.isActive()) {
            return call.finish(HttpStatus.FORBIDDEN, ClientCallOutcome.APPLICATION_INACTIVE,
                    "APPLICATION_INACTIVE", "Application désactivée");
        }

        String invalid = validate(request, minThreshold);
        if (invalid != null) {
            return call.finish(HttpStatus.BAD_REQUEST, ClientCallOutcome.INVALID_REQUEST, "INVALID_REQUEST", invalid);
        }

        if (!dataRightRepository.existsByClientApplicationIdAndDataset(application.getId(), request.getDataset())) {
            return call.finish(HttpStatus.FORBIDDEN, ClientCallOutcome.DATASET_FORBIDDEN, "DATASET_FORBIDDEN",
                    "Dataset non accordé à cette application : " + request.getDataset());
        }

        int limit = request.getLimit() == null ? DEFAULT_LIMIT : request.getLimit();
        double minScore = request.getThreshold() == null ? threshold : request.getThreshold();
        YenteResponse response;
        try {
            response = yente.match(request.getDataset(), request.getSchema(), request.getProperties(), minScore, limit);
        } catch (YenteTimeoutException e) {
            return call.finish(HttpStatus.GATEWAY_TIMEOUT, ClientCallOutcome.YENTE_TIMEOUT, "SCREENING_TIMEOUT",
                    "Le moteur de vérification n'a pas répondu à temps ; la vérification n'a pas été faite");
        } catch (YenteUnavailableException e) {
            log.error("API client : Yente injoignable (requête {}) : {}", requestId, e.getMessage());
            return call.finish(HttpStatus.SERVICE_UNAVAILABLE, ClientCallOutcome.YENTE_UNAVAILABLE,
                    "SCREENING_UNAVAILABLE",
                    "Le moteur de vérification est indisponible ; la vérification n'a pas été faite");
        }

        if (response.status() >= 500) {
            log.error("API client : Yente HTTP {} (requête {}) : {}", response.status(), requestId, response.body());
            return call.finish(HttpStatus.BAD_GATEWAY, ClientCallOutcome.YENTE_ERROR, "SCREENING_ERROR",
                    "Le moteur de vérification a répondu en erreur ; la vérification n'a pas été faite");
        }
        if (response.status() != 200) {
            HttpStatus status = Optional.ofNullable(HttpStatus.resolve(response.status())).orElse(HttpStatus.BAD_REQUEST);
            return call.finish(status, ClientCallOutcome.YENTE_REJECTED, "SCREENING_REJECTED",
                    "Requête refusée par le moteur de vérification : " + truncate(response.body(), 500));
        }

        JsonNode yenteResult;
        try {
            yenteResult = objectMapper.readTree(response.body()).path("responses").path(YenteMatchGateway.QUERY_KEY);
        } catch (JsonProcessingException e) {
            yenteResult = null;
        }
        if (yenteResult == null || yenteResult.isMissingNode() || !yenteResult.path("results").isArray()) {
            log.error("API client : réponse Yente illisible (requête {}) : {}", requestId, truncate(response.body(), 500));
            return call.finish(HttpStatus.BAD_GATEWAY, ClientCallOutcome.YENTE_ERROR, "SCREENING_ERROR",
                    "Réponse du moteur de vérification illisible ; la vérification n'a pas été faite");
        }

        ClientVerificationResponse body = new ClientVerificationResponse(requestId, calledAt, request.getDataset(), yenteResult);
        JsonNode results = yenteResult.path("results");
        Double topScore = null;
        for (JsonNode r : results) {
            if (r.path("score").isNumber()) {
                double score = r.path("score").asDouble();
                topScore = topScore == null ? score : Math.max(topScore, score);
            }
        }
        call.resultCount = results.size();
        call.topScore = topScore;
        return call.finish(HttpStatus.OK, ClientCallOutcome.SUCCESS, body, null);
    }

    /** Identifiant de fiche Yente : il entre dans le chemin de l'URL, rien d'autre n'est accepté. */
    static final Pattern ENTITY_ID_PATTERN = Pattern.compile("[A-Za-z0-9._-]{1,200}");
    /** Dataset (collection) qui couvre tous les datasets indexés : l'accorder donne accès à toutes les fiches. */
    static final String ALL_DATASETS = "default";
    /** Libellé de {@code client_history.schema_name} pour une lecture de fiche. */
    static final String ENTITY_CALL_LABEL = "entity";

    /**
     * Lecture d'une fiche Yente ({@code GET /entities/{id}}) par une application cliente. La fiche n'est renvoyée que si
     * l'un de ses datasets est accordé à l'application (ou si {@code default} l'est) ; sinon 404, comme une fiche
     * inexistante, pour ne pas révéler qu'elle existe.
     */
    public Result entity(String keycloakClientId, String entityId) {
        String requestId = UUID.randomUUID().toString();
        LocalDateTime calledAt = LocalDateTime.now();
        long start = System.nanoTime();

        Optional<ClientApplication> found = findApplication(keycloakClientId);
        if (found.isEmpty()) {
            log.warn("API client : application inconnue « {} » (requête {})", keycloakClientId, requestId);
            return error(requestId, HttpStatus.FORBIDDEN, "APPLICATION_UNKNOWN",
                    "Application non enregistrée dans swift-check-aml");
        }
        ClientApplication application = found.get();
        CallRecord call = new CallRecord(requestId, application, calledAt, start, null,
                Map.of("entityId", String.valueOf(entityId)), ENTITY_CALL_LABEL);

        if (!application.isActive()) {
            return call.finish(HttpStatus.FORBIDDEN, ClientCallOutcome.APPLICATION_INACTIVE,
                    "APPLICATION_INACTIVE", "Application désactivée");
        }
        if (entityId == null || !ENTITY_ID_PATTERN.matcher(entityId).matches()) {
            return call.finish(HttpStatus.BAD_REQUEST, ClientCallOutcome.INVALID_REQUEST, "INVALID_REQUEST",
                    "Identifiant de fiche invalide (lettres, chiffres, ., _ et - seulement)");
        }

        YenteResponse response;
        try {
            response = yente.entity(entityId);
        } catch (YenteTimeoutException e) {
            return call.finish(HttpStatus.GATEWAY_TIMEOUT, ClientCallOutcome.YENTE_TIMEOUT, "SCREENING_TIMEOUT",
                    "Le moteur de vérification n'a pas répondu à temps");
        } catch (YenteUnavailableException e) {
            log.error("API client : Yente injoignable (requête {}) : {}", requestId, e.getMessage());
            return call.finish(HttpStatus.SERVICE_UNAVAILABLE, ClientCallOutcome.YENTE_UNAVAILABLE,
                    "SCREENING_UNAVAILABLE", "Le moteur de vérification est indisponible");
        }
        if (response.status() == 404) {
            return call.finish(HttpStatus.NOT_FOUND, ClientCallOutcome.YENTE_REJECTED, "ENTITY_NOT_FOUND",
                    "Fiche introuvable : " + entityId);
        }
        if (response.status() >= 500) {
            log.error("API client : Yente HTTP {} (requête {}) : {}", response.status(), requestId, response.body());
            return call.finish(HttpStatus.BAD_GATEWAY, ClientCallOutcome.YENTE_ERROR, "SCREENING_ERROR",
                    "Le moteur de vérification a répondu en erreur");
        }
        if (response.status() != 200) {
            HttpStatus status = Optional.ofNullable(HttpStatus.resolve(response.status())).orElse(HttpStatus.BAD_REQUEST);
            return call.finish(status, ClientCallOutcome.YENTE_REJECTED, "SCREENING_REJECTED",
                    "Requête refusée par le moteur de vérification : " + truncate(response.body(), 500));
        }

        JsonNode entity;
        try {
            entity = objectMapper.readTree(response.body());
        } catch (JsonProcessingException e) {
            entity = null;
        }
        if (entity == null || !entity.isObject()) {
            return call.finish(HttpStatus.BAD_GATEWAY, ClientCallOutcome.YENTE_ERROR, "SCREENING_ERROR",
                    "Réponse du moteur de vérification illisible");
        }

        List<String> granted = dataRightRepository.findByClientApplicationIdOrderByDatasetAsc(application.getId())
                .stream().map(r -> r.getDataset()).toList();
        boolean allowed = granted.contains(ALL_DATASETS);
        for (JsonNode ds : entity.path("datasets")) {
            allowed = allowed || granted.contains(ds.asText());
        }
        if (!allowed) {
            return call.finish(HttpStatus.NOT_FOUND, ClientCallOutcome.DATASET_FORBIDDEN, "ENTITY_NOT_FOUND",
                    "Fiche introuvable : " + entityId);
        }
        call.resultCount = 1;
        return call.finish(HttpStatus.OK, ClientCallOutcome.SUCCESS,
                new ClientEntityResponse(requestId, calledAt, entity), null);
    }

    /**
     * État du service pour l'application qui appelle, non enregistré dans l'historique : 403 si elle est inconnue ou
     * désactivée (même codes que la vérification), sinon {@code {status, application, datasets}} avec 200 si le moteur
     * est prêt et 503 sinon. Sert au bouton « Tester la connexion » des applications clientes.
     */
    public Result health(String keycloakClientId) {
        Optional<ClientApplication> found = findApplication(keycloakClientId);
        if (found.isEmpty()) {
            return error(null, HttpStatus.FORBIDDEN, "APPLICATION_UNKNOWN", "Application non enregistrée dans swift-check-aml");
        }
        ClientApplication application = found.get();
        if (!application.isActive()) {
            return error(null, HttpStatus.FORBIDDEN, "APPLICATION_INACTIVE", "Application désactivée");
        }
        List<String> datasets = dataRightRepository.findByClientApplicationIdOrderByDatasetAsc(application.getId())
                .stream().map(r -> r.getDataset()).toList();
        boolean up = yente.ready();
        return new Result(null, up ? 200 : 503,
                Map.of("status", up ? "UP" : "DOWN", "application", application.getName(), "datasets", datasets));
    }

    /** @return le motif du refus, ou {@code null} si la requête est valide */
    static String validate(ClientVerificationRequest request, double minThreshold) {
        if (request == null) {
            return "Corps de requête absent";
        }
        if (request.getDataset() == null || !DATASET_PATTERN.matcher(request.getDataset()).matches()) {
            return "dataset obligatoire (lettres, chiffres, _ et - seulement)";
        }
        if (request.getSchema() == null || !SCHEMA_PATTERN.matcher(request.getSchema()).matches()) {
            return "schema obligatoire (schéma FollowTheMoney : Person, Company, Organization, LegalEntity…)";
        }
        Map<String, List<String>> properties = request.getProperties();
        if (properties == null || properties.isEmpty()
                || properties.values().stream().allMatch(v -> v == null || v.stream().allMatch(s -> s == null || s.isBlank()))) {
            return "properties obligatoire : au moins une valeur, par exemple {\"name\": [\"Jean Dupont\"]}";
        }
        if (request.getLimit() != null && (request.getLimit() < 1 || request.getLimit() > MAX_LIMIT)) {
            return "limit doit être compris entre 1 et " + MAX_LIMIT;
        }
        if (request.getThreshold() != null
                && (request.getThreshold().isNaN() || request.getThreshold() < minThreshold || request.getThreshold() > 1)) {
            return "threshold doit être compris entre " + minThreshold + " et 1";
        }
        if (request.getExternalReference() != null && request.getExternalReference().length() > MAX_EXTERNAL_REFERENCE) {
            return "externalReference : " + MAX_EXTERNAL_REFERENCE + " caractères au plus";
        }
        return null;
    }

    private static Result error(String requestId, HttpStatus status, String code, String message) {
        return new Result(requestId, status.value(), new ClientApiError(requestId, code, message));
    }

    private static String truncate(String s, int max) {
        if (s == null) {
            return null;
        }
        return s.length() <= max ? s : s.substring(0, max) + "…";
    }

    /** Un appel en cours : écrit sa ligne de {@code client_history} quand il se termine. */
    private final class CallRecord {
        private final String requestId;
        private final ClientApplication application;
        private final LocalDateTime calledAt;
        private final long start;
        private final ClientVerificationRequest request;
        /** Ce qui est enregistré dans {@code request_json} : la requête de vérification, ou l'identifiant de fiche. */
        private final Object payload;
        private final String schemaLabel;
        private Integer resultCount;
        private Double topScore;

        CallRecord(String requestId, ClientApplication application, LocalDateTime calledAt, long start,
                   ClientVerificationRequest request) {
            this(requestId, application, calledAt, start, request, request, request == null ? null : request.getSchema());
        }

        CallRecord(String requestId, ClientApplication application, LocalDateTime calledAt, long start,
                   ClientVerificationRequest request, Object payload, String schemaLabel) {
            this.requestId = requestId;
            this.application = application;
            this.calledAt = calledAt;
            this.start = start;
            this.request = request;
            this.payload = payload;
            this.schemaLabel = schemaLabel;
        }

        Result finish(HttpStatus status, ClientCallOutcome outcome, String code, String message) {
            return finish(status, outcome, new ClientApiError(requestId, code, message), message);
        }

        Result finish(HttpStatus status, ClientCallOutcome outcome, Object body, String errorMessage) {
            ClientHistory history = new ClientHistory();
            history.setRequestId(requestId);
            history.setClientApplication(application);
            history.setCalledAt(calledAt);
            if (request != null) {
                history.setDataset(truncate(request.getDataset(), 255));
                history.setExternalReference(truncate(request.getExternalReference(), MAX_EXTERNAL_REFERENCE));
            }
            history.setSchemaName(truncate(schemaLabel, 100));
            history.setRequestJson(toJson(payload));
            history.setResponseJson(toJson(body));
            history.setHttpStatus(status.value());
            history.setOutcome(outcome);
            history.setResultCount(resultCount);
            history.setTopScore(topScore);
            history.setDurationMs((System.nanoTime() - start) / 1_000_000);
            history.setErrorMessage(truncate(errorMessage, MAX_ERROR_MESSAGE));
            historyRepository.save(history);
            return new Result(requestId, status.value(), body);
        }

        private String toJson(Object value) {
            if (value == null) {
                return null;
            }
            try {
                return objectMapper.writeValueAsString(value);
            } catch (JsonProcessingException e) {
                return null;
            }
        }
    }
}
