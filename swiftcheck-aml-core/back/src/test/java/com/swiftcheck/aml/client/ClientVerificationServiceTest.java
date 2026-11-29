package com.swiftcheck.aml.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import com.swiftcheck.aml.client.dto.ClientApiError;
import com.swiftcheck.aml.client.dto.ClientVerificationRequest;
import com.swiftcheck.aml.client.dto.ClientVerificationResponse;
import com.swiftcheck.aml.entities.ClientApplication;
import com.swiftcheck.aml.entities.ClientApplicationStatus;
import com.swiftcheck.aml.entities.ClientCallOutcome;
import com.swiftcheck.aml.entities.ClientHistory;
import com.swiftcheck.aml.repositories.ClientApplicationRepository;
import com.swiftcheck.aml.repositories.ClientDataRightRepository;
import com.swiftcheck.aml.repositories.ClientHistoryRepository;

/** Vérification par une application cliente, contre un faux Yente local. */
class ClientVerificationServiceTest {

    private static final String CLIENT_ID = "avo-maitrise-cabinet-x";
    private static final String MATCH_OK = "{\"responses\":{\"q\":{\"status\":200,\"results\":["
            + "{\"id\":\"Q1\",\"caption\":\"Jean Dupont\",\"schema\":\"Person\",\"score\":0.91,\"match\":true},"
            + "{\"id\":\"Q2\",\"caption\":\"Jean Dupond\",\"schema\":\"Person\",\"score\":0.74,\"match\":false}],"
            + "\"total\":{\"value\":2,\"relation\":\"eq\"},\"query\":{}}},\"limit\":10}";

    private HttpServer yente;
    private final AtomicReference<String> lastPath = new AtomicReference<>();
    private final AtomicReference<String> lastBody = new AtomicReference<>();
    private volatile int yenteStatus = 200;
    private volatile String yenteBody = MATCH_OK;
    private volatile long yenteDelayMs = 0;

    private ClientApplicationRepository applications;
    private ClientDataRightRepository rights;
    private ClientHistoryRepository history;
    private ClientApplication application;

    @BeforeEach
    void setUp() throws IOException {
        yente = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        yente.createContext("/", this::handle);
        yente.start();

        applications = mock(ClientApplicationRepository.class);
        rights = mock(ClientDataRightRepository.class);
        history = mock(ClientHistoryRepository.class);

        application = new ClientApplication();
        application.setId(7L);
        application.setKeycloakClientId(CLIENT_ID);
        application.setName("Cabinet X");
        application.setStatus(ClientApplicationStatus.ACTIVE);
        when(applications.findByKeycloakClientId(CLIENT_ID)).thenReturn(Optional.of(application));
        when(rights.existsByClientApplicationIdAndDataset(7L, "default")).thenReturn(true);
    }

    @AfterEach
    void stop() {
        yente.stop(0);
    }

    private void handle(HttpExchange ex) throws IOException {
        lastPath.set(ex.getRequestURI().toString());
        lastBody.set(new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
        if (yenteDelayMs > 0) {
            try {
                Thread.sleep(yenteDelayMs);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        byte[] bytes = yenteBody.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().add("Content-Type", "application/json");
        ex.sendResponseHeaders(yenteStatus, bytes.length);
        try (OutputStream out = ex.getResponseBody()) {
            out.write(bytes);
        }
    }

    private ClientVerificationService service(String yenteUrl, long timeoutMs) {
        ObjectMapper mapper = new ObjectMapper().registerModule(new JavaTimeModule());
        return new ClientVerificationService(applications, rights, history,
                new YenteMatchGateway(yenteUrl, timeoutMs), mapper, 0.7, 0.5, new ForbiddenClientIds("swiftcheck-frontend"));
    }

    private ClientVerificationService service() {
        return service("http://127.0.0.1:" + yente.getAddress().getPort(), 2000);
    }

    private static ClientVerificationRequest request(String dataset) {
        return new ClientVerificationRequest(dataset, "Person",
                Map.of("name", List.of("Jean Dupont")), "DOSSIER-1", null);
    }

    private ClientHistory savedHistory() {
        ArgumentCaptor<ClientHistory> captor = ArgumentCaptor.forClass(ClientHistory.class);
        verify(history).save(captor.capture());
        return captor.getValue();
    }

    @Test
    void renvoieLaReponseDeYenteEtEnregistreLAppel() {
        ClientVerificationService.Result result = service().verify(CLIENT_ID, request("default"));

        assertEquals(200, result.status());
        ClientVerificationResponse body = assertInstanceOf(ClientVerificationResponse.class, result.body());
        assertEquals(result.requestId(), body.requestId());
        assertEquals("default", body.dataset());
        assertEquals(2, body.yente().path("results").size());
        assertEquals("Jean Dupont", body.yente().path("results").get(0).path("caption").asText());

        assertTrue(lastPath.get().startsWith("/match/default?threshold=0.7&cutoff=0.7&limit=10"), lastPath.get());
        assertTrue(lastBody.get().contains("\"q\"") && lastBody.get().contains("Jean Dupont"), lastBody.get());

        ClientHistory h = savedHistory();
        assertEquals(ClientCallOutcome.SUCCESS, h.getOutcome());
        assertEquals(200, h.getHttpStatus());
        assertEquals(result.requestId(), h.getRequestId());
        assertEquals(2, h.getResultCount());
        assertEquals(0.91, h.getTopScore(), 1e-9);
        assertEquals("DOSSIER-1", h.getExternalReference());
        assertTrue(h.getRequestJson().contains("Jean Dupont"));
        assertTrue(h.getResponseJson().contains("Q1"));
        assertNull(h.getErrorMessage());
    }

    @Test
    void applicationInconnueRefuseeSansHistorique() {
        ClientVerificationService.Result result = service().verify("inconnue", request("default"));

        assertEquals(403, result.status());
        assertEquals("APPLICATION_UNKNOWN", ((ClientApiError) result.body()).error());
        verify(history, never()).save(any());
        assertNull(lastPath.get());
    }

    @Test
    void frontJamaisApplicationClienteMemeEnregistre() {
        ClientApplication front = new ClientApplication();
        front.setId(9L);
        front.setKeycloakClientId("swiftcheck-frontend");
        front.setStatus(ClientApplicationStatus.ACTIVE);
        when(applications.findByKeycloakClientId("swiftcheck-frontend")).thenReturn(Optional.of(front));

        ClientVerificationService.Result result = service().verify("swiftcheck-frontend", request("default"));

        assertEquals(403, result.status());
        assertEquals("APPLICATION_UNKNOWN", ((ClientApiError) result.body()).error());
        assertEquals(403, service().entity("SwiftCheck-Frontend", "Q1").status());
        assertNull(lastPath.get());
    }

    @Test
    void applicationInactiveRefusee() {
        application.setStatus(ClientApplicationStatus.INACTIVE);

        ClientVerificationService.Result result = service().verify(CLIENT_ID, request("default"));

        assertEquals(403, result.status());
        assertEquals(ClientCallOutcome.APPLICATION_INACTIVE, savedHistory().getOutcome());
        assertNull(lastPath.get());
    }

    @Test
    void datasetNonAccordeRefuse() {
        ClientVerificationService.Result result = service().verify(CLIENT_ID, request("eu_fsf"));

        assertEquals(403, result.status());
        assertEquals("DATASET_FORBIDDEN", ((ClientApiError) result.body()).error());
        assertEquals(ClientCallOutcome.DATASET_FORBIDDEN, savedHistory().getOutcome());
        assertNull(lastPath.get());
    }

    @Test
    void datasetQuiSortirait_DuCheminRefuse() {
        ClientVerificationService.Result result = service().verify(CLIENT_ID, request("../updatez"));

        assertEquals(400, result.status());
        assertEquals(ClientCallOutcome.INVALID_REQUEST, savedHistory().getOutcome());
        assertNull(lastPath.get());
    }

    @Test
    void requetesInvalides() {
        assertTrue(ClientVerificationService.validate(null, 0.5) != null);
        assertTrue(ClientVerificationService.validate(new ClientVerificationRequest("default", null,
                Map.of("name", List.of("x")), null, null), 0.5) != null);
        assertTrue(ClientVerificationService.validate(new ClientVerificationRequest("default", "Person",
                Map.of("name", List.of(" ")), null, null), 0.5) != null);
        assertTrue(ClientVerificationService.validate(new ClientVerificationRequest("default", "Person",
                Map.of("name", List.of("x")), null, 51), 0.5) != null);
        assertNull(ClientVerificationService.validate(new ClientVerificationRequest("default", "Person",
                Map.of("name", List.of("x")), null, 50), 0.5));
        // Seuil choisi par le client : entre le plancher du serveur et 1
        assertTrue(ClientVerificationService.validate(new ClientVerificationRequest("default", "Person",
                Map.of("name", List.of("x")), null, null, 0.49), 0.5) != null);
        assertTrue(ClientVerificationService.validate(new ClientVerificationRequest("default", "Person",
                Map.of("name", List.of("x")), null, null, 1.01), 0.5) != null);
        assertNull(ClientVerificationService.validate(new ClientVerificationRequest("default", "Person",
                Map.of("name", List.of("x")), null, null, 0.5), 0.5));
    }

    @Test
    void seuilChoisiParLeClientEnvoyeAYente() {
        ClientVerificationRequest r = new ClientVerificationRequest("default", "Person",
                Map.of("name", List.of("Jean Dupont")), null, null, 0.5);

        assertEquals(200, service().verify(CLIENT_ID, r).status());
        assertTrue(lastPath.get().startsWith("/match/default?threshold=0.5&cutoff=0.5&limit=10"), lastPath.get());
    }

    @Test
    void seuilSousLePlancherRefuse() {
        ClientVerificationRequest r = new ClientVerificationRequest("default", "Person",
                Map.of("name", List.of("Jean Dupont")), null, null, 0.3);

        ClientVerificationService.Result result = service().verify(CLIENT_ID, r);

        assertEquals(400, result.status());
        assertNull(lastPath.get());
    }

    private static final String ENTITY = "{\"id\":\"Q1\",\"caption\":\"Jean Dupont\",\"schema\":\"Person\","
            + "\"datasets\":[\"fr_pep_hatvp\"],\"last_change\":\"2026-11-20T10:00:00\",\"properties\":{}}";

    private static com.swiftcheck.aml.entities.ClientDataRight right(String dataset) {
        com.swiftcheck.aml.entities.ClientDataRight r = new com.swiftcheck.aml.entities.ClientDataRight();
        r.setDataset(dataset);
        return r;
    }

    @Test
    void ficheRenvoyeeAvecLeDatasetDefault() {
        when(rights.findByClientApplicationIdOrderByDatasetAsc(7L)).thenReturn(List.of(right("default")));
        yenteBody = ENTITY;

        ClientVerificationService.Result result = service().entity(CLIENT_ID, "Q1");

        assertEquals(200, result.status());
        com.swiftcheck.aml.client.dto.ClientEntityResponse body =
                assertInstanceOf(com.swiftcheck.aml.client.dto.ClientEntityResponse.class, result.body());
        assertEquals("2026-11-20T10:00:00", body.entity().path("last_change").asText());
        assertEquals("/entities/Q1", lastPath.get());
        ClientHistory h = savedHistory();
        assertEquals(ClientCallOutcome.SUCCESS, h.getOutcome());
        assertEquals("entity", h.getSchemaName());
        assertTrue(h.getRequestJson().contains("Q1"));
    }

    @Test
    void ficheRenvoyeeSiUnDeSesDatasetsEstAccorde() {
        when(rights.findByClientApplicationIdOrderByDatasetAsc(7L)).thenReturn(List.of(right("fr_pep_hatvp")));
        yenteBody = ENTITY;

        assertEquals(200, service().entity(CLIENT_ID, "Q1").status());
    }

    @Test
    void ficheHorsDesDatasetsAccordesDevient404() {
        when(rights.findByClientApplicationIdOrderByDatasetAsc(7L)).thenReturn(List.of(right("eu_fsf")));
        yenteBody = ENTITY;

        ClientVerificationService.Result result = service().entity(CLIENT_ID, "Q1");

        assertEquals(404, result.status());
        assertEquals("ENTITY_NOT_FOUND", ((ClientApiError) result.body()).error());
        assertEquals(ClientCallOutcome.DATASET_FORBIDDEN, savedHistory().getOutcome());
    }

    @Test
    void ficheInexistanteDevient404() {
        yenteStatus = 404;
        yenteBody = "{\"detail\":\"Not found\"}";

        assertEquals(404, service().entity(CLIENT_ID, "Q404").status());
    }

    @Test
    void identifiantDeFicheInvalideRefuse() {
        assertEquals(400, service().entity(CLIENT_ID, "../updatez").status());
        assertNull(lastPath.get());
    }

    @Test
    void sante() {
        yenteBody = "{\"status\":\"ok\"}";
        when(rights.findByClientApplicationIdOrderByDatasetAsc(7L)).thenReturn(List.of(right("default")));
        ClientVerificationService.Result up = service().health(CLIENT_ID);
        assertEquals(200, up.status());
        assertEquals("/readyz", lastPath.get());
        assertEquals(Map.of("status", "UP", "application", "Cabinet X", "datasets", List.of("default")), up.body());

        yenteStatus = 503;
        assertEquals(503, service().health(CLIENT_ID).status());
    }

    @Test
    void santeApplicationInconnueOuDesactivee() {
        ClientVerificationService.Result unknown = service().health("inconnue");
        assertEquals(403, unknown.status());
        assertEquals("APPLICATION_UNKNOWN", ((ClientApiError) unknown.body()).error());

        application.setStatus(ClientApplicationStatus.INACTIVE);
        assertEquals("APPLICATION_INACTIVE", ((ClientApiError) service().health(CLIENT_ID).body()).error());
        assertNull(lastPath.get());
        verify(history, never()).save(any());
    }

    @Test
    void erreurDeYenteDevient502() {
        yenteStatus = 500;
        yenteBody = "{\"detail\":\"boom\"}";

        ClientVerificationService.Result result = service().verify(CLIENT_ID, request("default"));

        assertEquals(502, result.status());
        assertEquals(ClientCallOutcome.YENTE_ERROR, savedHistory().getOutcome());
    }

    @Test
    void refusDeYenteGardeSonStatut() {
        yenteStatus = 400;
        yenteBody = "{\"detail\":\"Invalid schema\"}";

        ClientVerificationService.Result result = service().verify(CLIENT_ID, request("default"));

        assertEquals(400, result.status());
        assertEquals(ClientCallOutcome.YENTE_REJECTED, savedHistory().getOutcome());
    }

    @Test
    void yenteInjoignableDevient503() throws IOException {
        int closedPort;
        try (ServerSocket socket = new ServerSocket(0)) {
            closedPort = socket.getLocalPort();
        }

        ClientVerificationService.Result result = service("http://127.0.0.1:" + closedPort, 2000)
                .verify(CLIENT_ID, request("default"));

        assertEquals(503, result.status());
        assertEquals("SCREENING_UNAVAILABLE", ((ClientApiError) result.body()).error());
        assertEquals(ClientCallOutcome.YENTE_UNAVAILABLE, savedHistory().getOutcome());
    }

    @Test
    void yenteTropLentDevient504() {
        yenteDelayMs = 1500;

        ClientVerificationService.Result result = service("http://127.0.0.1:" + yente.getAddress().getPort(), 300)
                .verify(CLIENT_ID, request("default"));

        assertEquals(504, result.status());
        assertEquals(ClientCallOutcome.YENTE_TIMEOUT, savedHistory().getOutcome());
    }

    @Test
    void reponseIllisibleDevient502() {
        yenteBody = "{\"responses\":{}}";

        ClientVerificationService.Result result = service().verify(CLIENT_ID, request("default"));

        assertEquals(502, result.status());
        assertEquals(ClientCallOutcome.YENTE_ERROR, savedHistory().getOutcome());
    }
}
