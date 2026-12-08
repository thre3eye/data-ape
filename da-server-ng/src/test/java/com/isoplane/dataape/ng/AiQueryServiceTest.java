package com.isoplane.dataape.ng;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import org.apache.commons.configuration2.BaseConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.isoplane.dataape.ng.AiQueryService.AiDisabledException;
import com.isoplane.dataape.ng.AiQueryService.AiQueryException;
import com.isoplane.dataape.ng.AiQueryService.AiQueryResult;
import com.isoplane.dataape.ng.AiQueryService.AiQuotaExceededException;

class AiQueryServiceTest {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final Map<String, String> SAMPLE_FIELDS = Map.of(
            "_id", "objectId",
            "symbol", "string",
            "price", "double",
            "qty", "int",
            "createdMs", "long",
            "active", "bool",
            "notes", "string");

    @Test
    @SuppressWarnings("unchecked")
    void parsesValidGeminiResponseAndCoercesTypes() throws Exception {
        BaseConfiguration cfg = enabledConfig("test-key-123");
        HttpClient http = mock(HttpClient.class);
        HttpResponse<String> resp = mock(HttpResponse.class);
        when(resp.statusCode()).thenReturn(200);
        String inner = """
                {
                  "select": [
                    {"key": "symbol", "op": "stw", "val": "AAP"},
                    {"key": "price", "op": "gte", "val": "125.5"},
                    {"key": "qty", "op": "gt", "val": "10"},
                    {"key": "createdMs", "op": "gte", "val": 1700000000000},
                    {"key": "active", "op": "eq", "val": "true"},
                    {"key": "notes", "op": "exst", "val": "should-be-omitted"}
                  ],
                  "sort": [
                    {"key": "price", "dir": "-1"}
                  ],
                  "explanation": "Matches active symbols starting with AAP and price >= 125.5."
                }
                """;
        when(resp.body()).thenReturn(geminiEnvelope(inner));
        when(http.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class))).thenReturn(resp);

        Clock clock = Clock.fixed(Instant.parse("2026-12-08T15:00:00Z"), AiQueryService.DEFAULT_ZONE);
        AiQueryService service = new AiQueryService(() -> cfg, http, clock, k -> null);

        assertTrue(service.isEnabled());
        AiQueryResult result = service.generateQuery("orders", SAMPLE_FIELDS, "active AAP orders over 125.5");

        assertEquals(6, result.select().size());
        assertEquals("AAP", result.select().get(0).val());
        assertEquals(125.5d, result.select().get(1).val());
        assertEquals(10, result.select().get(2).val());
        assertEquals(1700000000000L, result.select().get(3).val());
        assertEquals(true, result.select().get(4).val());
        assertEquals("exst", result.select().get(5).op());
        assertNull(result.select().get(5).val());

        assertEquals(1, result.sort().size());
        assertEquals("price", result.sort().get(0).key());
        assertEquals("-1", result.sort().get(0).dir());
        assertTrue(result.explanation().contains("AAP"));

        ArgumentCaptor<HttpRequest> captor = ArgumentCaptor.forClass(HttpRequest.class);
        verify(http).send(captor.capture(), any());
        HttpRequest sent = captor.getValue();
        assertEquals("test-key-123", sent.headers().firstValue("X-goog-api-key").orElse(null));
        assertFalse(sent.uri().toString().contains("test-key-123"));
        assertTrue(sent.uri().toString().endsWith("/models/gemini-flash-lite-latest:generateContent"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void rejectsHallucinatedFieldsInSelectOrSort() throws Exception {
        BaseConfiguration cfg = enabledConfig("test-key");
        HttpClient http = mock(HttpClient.class);
        HttpResponse<String> resp = mock(HttpResponse.class);
        when(resp.statusCode()).thenReturn(200);
        when(http.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class))).thenReturn(resp);

        AiQueryService service = new AiQueryService(() -> cfg, http,
                Clock.fixed(Instant.now(), AiQueryService.DEFAULT_ZONE), k -> null);

        when(resp.body()).thenReturn(geminiEnvelope("""
                {"select":[{"key":"hallucinatedField","op":"eq","val":"x"}],"sort":[],"explanation":"bad"}
                """));
        AiQueryException selectEx = assertThrows(AiQueryException.class,
                () -> service.generateQuery("orders", SAMPLE_FIELDS, "find hallucinated"));
        assertTrue(selectEx.getMessage().contains("hallucinatedField"));

        when(resp.body()).thenReturn(geminiEnvelope("""
                {"select":[],"sort":[{"key":"missingSort","dir":"1"}],"explanation":"bad"}
                """));
        AiQueryException sortEx = assertThrows(AiQueryException.class,
                () -> service.generateQuery("orders", SAMPLE_FIELDS, "sort missing"));
        assertTrue(sortEx.getMessage().contains("missingSort"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void rejectsInvalidOperatorOrSortDirectionViaJsonHelper() throws Exception {
        BaseConfiguration cfg = enabledConfig("test-key");
        HttpClient http = mock(HttpClient.class);
        HttpResponse<String> resp = mock(HttpResponse.class);
        when(resp.statusCode()).thenReturn(200);
        when(http.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class))).thenReturn(resp);

        AiQueryService service = new AiQueryService(() -> cfg, http,
                Clock.fixed(Instant.now(), AiQueryService.DEFAULT_ZONE), k -> null);

        when(resp.body()).thenReturn(geminiEnvelope("""
                {"select":[{"key":"price","op":"$gte","val":"10"}],"sort":[],"explanation":"bad op"}
                """));
        assertThrows(AiQueryException.class,
                () -> service.generateQuery("orders", SAMPLE_FIELDS, "price >= 10"));

        when(resp.body()).thenReturn(geminiEnvelope("""
                {"select":[],"sort":[{"key":"price","dir":"0"}],"explanation":"bad sort"}
                """));
        assertThrows(AiQueryException.class,
                () -> service.generateQuery("orders", SAMPLE_FIELDS, "sort price"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void enforcesDailyQuotaAndResetsAtMidnight() throws Exception {
        BaseConfiguration cfg = enabledConfig("test-key");
        cfg.setProperty("ai.query.maxDailyCalls", 2);

        HttpClient http = mock(HttpClient.class);
        HttpResponse<String> resp = mock(HttpResponse.class);
        when(resp.statusCode()).thenReturn(200);
        when(resp.body()).thenReturn(geminiEnvelope("""
                {"select":[{"key":"active","op":"eq","val":"true"}],"sort":[],"explanation":"ok"}
                """));
        when(http.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class))).thenReturn(resp);

        ZoneId ny = ZoneId.of("America/New_York");
        Instant beforeMidnight = ZonedDateTime.of(2026, 12, 8, 23, 55, 0, 0, ny).toInstant();
        Instant afterMidnight = ZonedDateTime.of(2026, 12, 9, 0, 1, 0, 0, ny).toInstant();
        AtomicReference<Instant> now = new AtomicReference<>(beforeMidnight);
        Clock mutableClock = new Clock() {
            @Override
            public ZoneId getZone() {
                return ny;
            }

            @Override
            public Clock withZone(ZoneId zone) {
                return this;
            }

            @Override
            public Instant instant() {
                return now.get();
            }
        };

        AiQueryService service = new AiQueryService(() -> cfg, http, mutableClock, k -> null);
        service.generateQuery("orders", SAMPLE_FIELDS, "first");
        service.generateQuery("orders", SAMPLE_FIELDS, "second");
        assertThrows(AiQuotaExceededException.class,
                () -> service.generateQuery("orders", SAMPLE_FIELDS, "third"));

        now.set(afterMidnight);
        AiQueryResult nextDay = service.generateQuery("orders", SAMPLE_FIELDS, "next day");
        assertEquals(1, nextDay.select().size());
    }

    @Test
    void reportsDisabledWhenFlagOffOrSecretsMissing(@TempDir Path tempDir) throws Exception {
        BaseConfiguration disabledCfg = new BaseConfiguration();
        disabledCfg.setProperty("ai.query.enabled", false);
        disabledCfg.setProperty("ai.gemini.apiKey", "unused-key");
        AiQueryService disabled = new AiQueryService(() -> disabledCfg, mock(HttpClient.class),
                Clock.systemUTC(), k -> null);
        assertFalse(disabled.isEnabled());
        assertThrows(AiDisabledException.class,
                () -> disabled.generateQuery("orders", SAMPLE_FIELDS, "find all"));

        BaseConfiguration missingFileCfg = new BaseConfiguration();
        missingFileCfg.setProperty("ai.query.enabled", true);
        missingFileCfg.setProperty("ai.secrets.file", tempDir.resolve("missing.properties").toString());
        AiQueryService missingSecrets = new AiQueryService(() -> missingFileCfg, mock(HttpClient.class),
                Clock.systemUTC(), k -> null);
        assertFalse(missingSecrets.isEnabled());
        assertThrows(AiDisabledException.class,
                () -> missingSecrets.generateQuery("orders", SAMPLE_FIELDS, "find all"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void readsSecretsFileAndNeverLeaksKeyInErrorMessages(@TempDir Path tempDir) throws Exception {
        String secret = "secret-gemini-key-xyz";
        Path secretsFile = tempDir.resolve("ai.properties");
        Files.writeString(secretsFile, "ai.gemini.apiKey=" + secret + "\n");

        BaseConfiguration cfg = new BaseConfiguration();
        cfg.setProperty("ai.query.enabled", true);
        cfg.setProperty("ai.secrets.file", secretsFile.toString());

        HttpClient http = mock(HttpClient.class);
        HttpResponse<String> errResp = mock(HttpResponse.class);
        when(errResp.statusCode()).thenReturn(500);
        when(errResp.body()).thenReturn("Upstream error mentioning " + secret);
        when(http.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class)))
                .thenReturn(errResp)
                .thenThrow(new IOException("Connection reset"));

        AiQueryService service = new AiQueryService(() -> cfg, http,
                Clock.fixed(Instant.now(), AiQueryService.DEFAULT_ZONE), k -> null);
        assertTrue(service.isEnabled());

        AiQueryException httpEx = assertThrows(AiQueryException.class,
                () -> service.generateQuery("orders", SAMPLE_FIELDS, "find orders"));
        assertFalse(httpEx.getMessage().contains(secret));

        ArgumentCaptor<HttpRequest> captor = ArgumentCaptor.forClass(HttpRequest.class);
        verify(http).send(captor.capture(), any());
        assertEquals(secret, captor.getValue().headers().firstValue("X-goog-api-key").orElse(null));
        assertFalse(captor.getValue().uri().toString().contains(secret));

        AiQueryException ioEx = assertThrows(AiQueryException.class,
                () -> service.generateQuery("orders", SAMPLE_FIELDS, "find orders"));
        assertFalse(ioEx.getMessage().contains(secret));
    }

    @Test
    void validatesPromptBounds() {
        BaseConfiguration cfg = enabledConfig("test-key");
        AiQueryService service = new AiQueryService(() -> cfg, mock(HttpClient.class),
                Clock.systemUTC(), k -> null);

        assertThrows(IllegalArgumentException.class,
                () -> service.generateQuery("orders", SAMPLE_FIELDS, null));
        assertThrows(IllegalArgumentException.class,
                () -> service.generateQuery("orders", SAMPLE_FIELDS, "   "));
        assertThrows(IllegalArgumentException.class,
                () -> service.generateQuery("orders", SAMPLE_FIELDS, "a".repeat(501)));
    }

    @Test
    @SuppressWarnings("unchecked")
    void loadsDbAndTableAiHintsFromFallbackConfigAndAppendsToSystemInstruction(@TempDir Path tempDir)
            throws Exception {
        Files.writeString(tempDir.resolve("da-config.json"), """
                {
                  "database": [
                    {
                      "id": "at",
                      "aiHints": "ts_trd is epoch milliseconds.",
                      "tables": [
                        {
                          "id": "trade_ledger",
                          "aiHints": "trd_typ 1 means fill."
                        }
                      ]
                    }
                  ]
                }
                """);

        BaseConfiguration cfg = enabledConfig("test-key");
        cfg.setProperty("server.config.files", tempDir.toString());

        HttpClient http = mock(HttpClient.class);
        AtomicReference<String> sentBody = captureRequestBody(http);

        AiQueryService service = new AiQueryService(() -> cfg, http,
                Clock.fixed(Instant.parse("2026-12-08T15:00:00Z"), AiQueryService.DEFAULT_ZONE), k -> null);

        service.generateQuery("at", "trade_ledger", SAMPLE_FIELDS, "recent fills");

        JsonNode reqJson = JSON.readTree(sentBody.get());
        String sysText = reqJson.path("system_instruction").path("parts").get(0).path("text").asText();
        assertTrue(sysText.contains("ts_trd is epoch milliseconds."));
        assertTrue(sysText.contains("trd_typ 1 means fill."));
    }

    @Test
    @SuppressWarnings("unchecked")
    void prefersPerDbConfigOverFallbackConfigAndCapsHints(@TempDir Path tempDir) throws Exception {
        Files.writeString(tempDir.resolve("da-config.json"), """
                {
                  "database": [
                    {
                      "id": "at",
                      "aiHints": "fallback-db-hint",
                      "tables": [
                        {
                          "id": "orders",
                          "aiHints": "fallback-table-hint"
                        }
                      ]
                    }
                  ]
                }
                """);
        Files.writeString(tempDir.resolve("da-config.at.json"), """
                {
                  "database": [
                    {
                      "id": "at",
                      "aiHints": "primary-db-hint",
                      "tables": [
                        {
                          "id": "orders",
                          "aiHints": "primary-table-hint"
                        }
                      ]
                    }
                  ]
                }
                """);

        BaseConfiguration cfg = enabledConfig("test-key");
        cfg.setProperty("server.config.files", tempDir.toString());

        HttpClient http = mock(HttpClient.class);
        AtomicReference<String> sentBody = captureRequestBody(http);

        AiQueryService service = new AiQueryService(() -> cfg, http,
                Clock.fixed(Instant.parse("2026-12-08T15:00:00Z"), AiQueryService.DEFAULT_ZONE), k -> null);

        service.generateQuery("at", "orders", SAMPLE_FIELDS, "active orders");

        JsonNode reqJson = JSON.readTree(sentBody.get());
        String sysText = reqJson.path("system_instruction").path("parts").get(0).path("text").asText();
        assertTrue(sysText.contains("primary-db-hint"));
        assertTrue(sysText.contains("primary-table-hint"));
        assertFalse(sysText.contains("fallback-db-hint"));
        assertFalse(sysText.contains("fallback-table-hint"));

        // Long hints are capped safely, and malformed or path-traversal names never break query generation
        String longHint = "x".repeat(2500);
        Files.writeString(tempDir.resolve("da-config.capped.json"), """
                {"database":[{"id":"capped","aiHints":"%s"}]}
                """.formatted(longHint));
        assertEquals(AiQueryService.MAX_AI_HINTS_LENGTH,
                service.loadAiHints(cfg, "capped", "orders").length());

        Files.writeString(tempDir.resolve("da-config.broken.json"), "{not-valid-json");
        assertNull(service.loadAiHints(cfg, "broken", "orders"));
        assertNull(service.loadAiHints(cfg, "../escape", "orders"));
    }

    @SuppressWarnings("unchecked")
    private static AtomicReference<String> captureRequestBody(HttpClient http) throws Exception {
        HttpResponse<String> resp = mock(HttpResponse.class);
        when(resp.statusCode()).thenReturn(200);
        when(resp.body()).thenReturn(geminiEnvelope("""
                {"select":[{"key":"active","op":"eq","val":"true"}],"sort":[],"explanation":"ok"}
                """));
        AtomicReference<String> sentBody = new AtomicReference<>();
        when(http.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class))).thenAnswer(inv -> {
            HttpRequest req = inv.getArgument(0);
            var subscriber = HttpResponse.BodySubscribers.ofString(java.nio.charset.StandardCharsets.UTF_8);
            req.bodyPublisher().orElseThrow().subscribe(new java.util.concurrent.Flow.Subscriber<>() {
                @Override
                public void onSubscribe(java.util.concurrent.Flow.Subscription s) {
                    subscriber.onSubscribe(s);
                }

                @Override
                public void onNext(java.nio.ByteBuffer item) {
                    subscriber.onNext(java.util.List.of(item));
                }

                @Override
                public void onError(Throwable t) {
                    subscriber.onError(t);
                }

                @Override
                public void onComplete() {
                    subscriber.onComplete();
                    sentBody.set(subscriber.getBody().toCompletableFuture().join());
                }
            });
            return resp;
        });
        return sentBody;
    }

    private static BaseConfiguration enabledConfig(String apiKey) {
        BaseConfiguration cfg = new BaseConfiguration();
        cfg.setProperty("ai.query.enabled", true);
        cfg.setProperty("ai.gemini.apiKey", apiKey);
        return cfg;
    }

    private static String geminiEnvelope(String innerJson) throws Exception {
        JsonNode envelope = JSON.createObjectNode().set("candidates", JSON.createArrayNode().add(
                JSON.createObjectNode().set("content", JSON.createObjectNode().set("parts",
                        JSON.createArrayNode().add(JSON.createObjectNode().put("text", innerJson))))));
        return JSON.writeValueAsString(envelope);
    }
}
