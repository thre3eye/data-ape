package com.isoplane.dataape.ng;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.net.CookieManager;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import org.apache.commons.configuration2.BaseConfiguration;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.isoplane.dataape.ng.AiQueryService.AiDisabledException;
import com.isoplane.dataape.ng.AiQueryService.AiQueryException;
import com.isoplane.dataape.ng.AiQueryService.AiQueryResult;
import com.isoplane.dataape.ng.AiQueryService.AiQuotaExceededException;
import com.isoplane.dataape.ng.AiQueryService.SelectClause;
import com.isoplane.dataape.ng.AiQueryService.SortClause;
import com.isoplane.dataape.ng.MongoDriver.DADatabaseConnectionException;

class DataApeServerTest {
    @Test
    void startsWithPropertiesFiles(@TempDir Path directory) throws Exception {
        Path defaults = directory.resolve("defaults.properties");
        Path overrides = directory.resolve("overrides.properties");
        Files.writeString(defaults, "server.port=4100\nmongo.allowed.hosts=fixture:27017\n");
        Files.writeString(overrides, "server.port=4200\nruntime.version=${sys:java.version}\n");
        try (var config = new DataApeServer.ConfigUtil(defaults + "," + overrides, false);
                var server = new DataApeServer(config)) {
            assertEquals(4200, config.config().getInt("server.port"));
            assertEquals("fixture:27017", config.config().getString("mongo.allowed.hosts"));
            assertEquals(System.getProperty("java.version"), config.config().getString("runtime.version"));
            int port = server.start(0);
            assertEquals(403, request(HttpClient.newHttpClient(), port, "PUT", "/save/example/sample", "{}")
                    .statusCode());
        }
    }

    @Test
    void bindsToTheConfiguredAddress() throws Exception {
        var config = new BaseConfiguration();
        config.setProperty("server.bind.host", "127.0.0.2");
        MongoDriver mongo = mock(MongoDriver.class);
        try (DataApeServer server = new DataApeServer(new DataApeServer.ConfigUtil(config), mongo)) {
            int port = server.start(0);
            HttpRequest request = HttpRequest.newBuilder(URI.create("http://127.0.0.2:" + port
                    + "/save/example/sample")).PUT(HttpRequest.BodyPublishers.ofString("{}")).build();
            assertEquals(403, HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString())
                    .statusCode());
        }
    }

    @Test
    void legacyReadRoutesUseTheSameSessionAndWritesRemainDisabled() throws Exception {
        var config = new BaseConfiguration();
        config.setProperty("session.timeout.interval", 60);
        MongoDriver mongo = mock(MongoDriver.class);
        var db = new MongoDriver.DbDescription();
        db.name = "example";
        db.tables = List.of();
        when(mongo.connect(anyString(), anyString())).thenReturn(db);
        when(mongo.getTables(anyString(), anyString())).thenReturn(db);
        when(mongo.getData(anyString(), anyString(), anyString(), org.mockito.ArgumentMatchers.anyMap()))
                .thenReturn(Map.of("db", "example", "table", "sample", "dataSize", 0));

        try (DataApeServer server = new DataApeServer(new DataApeServer.ConfigUtil(config), mongo)) {
            int port = server.start(0);
            HttpClient client = HttpClient.newBuilder().cookieHandler(new CookieManager()).build();
            HttpResponse<String> connected = request(client, port, "POST", "/connect",
                    "{\"cstr\":\"mongodb://host/example\"}");
            assertEquals(200, connected.statusCode());
            assertTrue(connected.body().contains("\"dbName\":\"example\""));
            assertFalse(new ObjectMapper().readTree(connected.body()).get("aiEnabled").asBoolean());
            assertEquals(200, request(client, port, "GET", "/tables/example", "").statusCode());
            HttpResponse<String> data = request(client, port, "GET", "/data/example/sample?page=1", "");
            assertEquals(200, data.statusCode());
            assertTrue(data.body().contains("\"data\":{\""));
            assertEquals(403, request(client, port, "PUT", "/save/example/sample", "{}").statusCode());
            assertEquals(403, request(client, port, "DELETE", "/delete/example/sample/one", "").statusCode());

            var ids = org.mockito.ArgumentCaptor.forClass(String.class);
            verify(mongo).connect(ids.capture(), anyString());
            verify(mongo).getTables(ids.capture(), org.mockito.ArgumentMatchers.eq("example"));
            assertEquals(ids.getAllValues().get(0), ids.getAllValues().get(1));
        }
    }

    @Test
    void rejectsConnectionUriInUrlBeforeCallingMongo() throws Exception {
        var config = new BaseConfiguration();
        MongoDriver mongo = mock(MongoDriver.class);
        try (DataApeServer server = new DataApeServer(new DataApeServer.ConfigUtil(config), mongo)) {
            int port = server.start(0);
            HttpResponse<String> result = request(HttpClient.newHttpClient(), port, "POST",
                    "/connect?cstr=not-a-secret", "{\"cstr\":\"mongodb://host/example\"}");
            assertEquals(400, result.statusCode());
            verify(mongo, never()).connect(anyString(), anyString());
        }
    }

    @Test
    void disconnectRequiresCustomHeaderAndInvalidatesTheSession() throws Exception {
        var config = new BaseConfiguration();
        config.setProperty("dataape.write.enabled", true);
        config.setProperty("dataape.write.origin", "http://ape.test");
        MongoDriver mongo = mock(MongoDriver.class);
        var db = new MongoDriver.DbDescription();
        db.name = "example";
        when(mongo.connect(anyString(), anyString())).thenReturn(db);
        try (DataApeServer server = new DataApeServer(new DataApeServer.ConfigUtil(config), mongo)) {
            int port = server.start(0);
            HttpClient client = HttpClient.newBuilder().cookieHandler(new CookieManager()).build();
            var connected = request(client, port, "POST", "/connect", "{\"cstr\":\"mongodb://host/example\"}");
            String token = new ObjectMapper().readTree(connected.body()).get("writeToken").asText();
            assertEquals(403, request(client, port, "POST", "/disconnect", "{}").statusCode());
            verify(mongo, never()).disconnect(anyString());
            var disconnect = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/disconnect"))
                    .header("X-Data-Ape-Disconnect", "1")
                    .POST(HttpRequest.BodyPublishers.ofString("{}")).build();
            assertEquals(200, client.send(disconnect, HttpResponse.BodyHandlers.ofString()).statusCode());
            verify(mongo).disconnect(anyString());
            assertEquals(403, write(client, port, "{}", "http://ape.test", token).statusCode());
        }
    }

    @Test
    void writesRequireEnabledPolicySameOriginAndSessionToken() throws Exception {
        var config = new BaseConfiguration();
        config.setProperty("dataape.write.enabled", true);
        config.setProperty("dataape.write.origin", "http://ape.test");
        MongoDriver mongo = mock(MongoDriver.class);
        var db = new MongoDriver.DbDescription();
        db.name = "example";
        when(mongo.connect(anyString(), anyString())).thenReturn(db);
        when(mongo.replaceDocument(anyString(), anyString(), anyString(), anyString(), anyString())).thenReturn(true);
        try (DataApeServer server = new DataApeServer(new DataApeServer.ConfigUtil(config), mongo)) {
            int port = server.start(0);
            HttpClient client = HttpClient.newBuilder().cookieHandler(new CookieManager()).build();
            var connected = request(client, port, "POST", "/connect", "{\"cstr\":\"mongodb://host/example\"}");
            String token = new ObjectMapper().readTree(connected.body()).get("writeToken").asText();
            String body = "{\"original\":\"{}\",\"replacement\":\"{}\"}";
            assertEquals(403, write(client, port, body, "http://ape.test", "wrong").statusCode());
            assertEquals(403, write(client, port, body, "http://other.test", token).statusCode());
            assertEquals(403, write(HttpClient.newHttpClient(), port, body, "http://ape.test", token).statusCode());
            verify(mongo, never()).replaceDocument(anyString(), anyString(), anyString(), anyString(), anyString());
            var saved = write(client, port, body, "http://ape.test", token);
            assertEquals(200, saved.statusCode());
            assertTrue(saved.body().contains("\"result\":true"));
            verify(mongo).replaceDocument(anyString(), anyString(), anyString(), anyString(), anyString());

            var reconnected = request(client, port, "POST", "/connect", "{\"cstr\":\"mongodb://host/example\"}");
            String newToken = new ObjectMapper().readTree(reconnected.body()).get("writeToken").asText();
            assertEquals(403, write(client, port, body, "http://ape.test", token).statusCode());
            assertEquals(200, write(client, port, body, "http://ape.test", newToken).statusCode());
        }
    }

    @Test
    void documentRoutesDistinguishObjectIdsFromIdenticalStrings() throws Exception {
        var config = new BaseConfiguration();
        config.setProperty("dataape.write.enabled", true);
        config.setProperty("dataape.write.origin", "http://ape.test");
        MongoDriver mongo = mock(MongoDriver.class);
        var db = new MongoDriver.DbDescription();
        db.name = "example";
        when(mongo.connect(anyString(), anyString())).thenReturn(db);
        var oid = new ObjectId("5ccd00001234567890abcdef");
        when(mongo.getDocument(anyString(), anyString(), anyString(), org.mockito.ArgumentMatchers.any()))
                .thenReturn("{}");
        when(mongo.deleteDocument(anyString(), anyString(), anyString(), org.mockito.ArgumentMatchers.any()))
                .thenReturn(true);
        try (DataApeServer server = new DataApeServer(new DataApeServer.ConfigUtil(config), mongo)) {
            int port = server.start(0);
            HttpClient client = HttpClient.newBuilder().cookieHandler(new CookieManager()).build();
            var connected = request(client, port, "POST", "/connect", "{\"cstr\":\"mongodb://host/example\"}");
            String token = new ObjectMapper().readTree(connected.body()).get("writeToken").asText();
            String path = "/document/example/sample/" + oid.toHexString();
            assertEquals(200, request(client, port, "GET", path, "").statusCode());
            assertEquals(200, request(client, port, "GET", path + "?idType=objectId", "").statusCode());
            assertEquals(400, request(client, port, "GET", path + "?idType=invalid", "").statusCode());
            assertEquals(400, request(client, port, "GET", "/document/example/sample/bad?idType=objectId", "").statusCode());
            assertEquals(400, request(client, port, "GET", path + "?idType=objectId&idType=objectId", "").statusCode());
            verify(mongo).getDocument(anyString(), org.mockito.ArgumentMatchers.eq("example"),
                    org.mockito.ArgumentMatchers.eq("sample"), org.mockito.ArgumentMatchers.eq(oid.toHexString()));
            verify(mongo).getDocument(anyString(), org.mockito.ArgumentMatchers.eq("example"),
                    org.mockito.ArgumentMatchers.eq("sample"), org.mockito.ArgumentMatchers.eq(oid));
            var deletion = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port
                    + "/delete/example/sample/" + oid.toHexString() + "?idType=objectId"))
                    .header("Origin", "http://ape.test").header("X-Data-Ape-CSRF", token).DELETE().build();
            assertEquals(200, client.send(deletion, HttpResponse.BodyHandlers.ofString()).statusCode());
            verify(mongo).deleteDocument(anyString(), org.mockito.ArgumentMatchers.eq("example"),
                    org.mockito.ArgumentMatchers.eq("sample"), org.mockito.ArgumentMatchers.eq(oid));
        }
    }

    @Test
    void servesJavalinVueShellWebJarAssetsAndSelfUnregisteringWorker() throws Exception {
        var config = new BaseConfiguration();
        config.setProperty("server.static.files", "/nonexistent-legacy-web-root");
        config.setProperty("server.static.path", "/");
        MongoDriver mongo = mock(MongoDriver.class);
        try (DataApeServer server = new DataApeServer(new DataApeServer.ConfigUtil(config), mongo)) {
            int port = server.start(0);
            HttpClient client = HttpClient.newHttpClient();

            HttpResponse<String> index = request(client, port, "GET", "/", "");
            assertEquals(200, index.statusCode());
            assertTrue(index.headers().firstValue("Content-Type").orElse("").contains("text/html"));
            assertTrue(index.body().contains("/webjars/vue/3.5.45/dist/vue.global.prod.js"));
            assertTrue(index.body().contains("data-ape-app"));

            HttpResponse<String> vueJs = request(client, port, "GET",
                    "/webjars/vue/3.5.45/dist/vue.global.prod.js", "");
            assertEquals(200, vueJs.statusCode());
            assertTrue(vueJs.headers().firstValue("Content-Type").orElse("").contains("javascript"));
            assertTrue(vueJs.body().length() > 1000);

            HttpResponse<String> worker = request(client, port, "GET", "/ngsw-worker.js", "");
            assertEquals(200, worker.statusCode());
            assertTrue(worker.headers().firstValue("Content-Type").orElse("").contains("javascript"));
            assertTrue(worker.body().contains("unregister()"));

            assertEquals(200, request(client, port, "GET", "/da-theme.css", "").statusCode());
            assertEquals(200, request(client, port, "GET", "/da-store.js", "").statusCode());
        }
    }

    @Test
    void aiQueryRouteReturnsGeneratedQueryAndMapsErrors() throws Exception {
        var config = new BaseConfiguration();
        MongoDriver mongo = mock(MongoDriver.class);
        AiQueryService ai = mock(AiQueryService.class);
        var db = new MongoDriver.DbDescription();
        db.name = "example";
        db.tables = List.of();
        when(mongo.connect(anyString(), anyString())).thenReturn(db);
        when(ai.isEnabled()).thenReturn(true);

        Map<String, String> fieldMap = Map.of("symbol", "string", "price", "double");
        when(mongo.getFieldMap(anyString(), eq("example"), eq("sample")))
                .thenThrow(new DADatabaseConnectionException("DB not connected"))
                .thenReturn(fieldMap);
        when(ai.generateQuery(eq("example"), eq("sample"), eq(fieldMap), eq("find AAP")))
                .thenReturn(new AiQueryResult(
                        List.of(new SelectClause("symbol", "eq", "AAP"), new SelectClause("price", "exst", null)),
                        List.of(new SortClause("price", "-1")),
                        "Filter symbol = AAP where price exists"));
        when(ai.generateQuery(eq("example"), eq("sample"), eq(fieldMap), eq("quota")))
                .thenThrow(new AiQuotaExceededException("Daily AI query quota (200) exceeded"));
        when(ai.generateQuery(eq("example"), eq("sample"), eq(fieldMap), eq("disabled")))
                .thenThrow(new AiDisabledException("AI query helper is disabled"));
        when(ai.generateQuery(eq("example"), eq("sample"), eq(fieldMap), eq("bad-ai")))
                .thenThrow(new AiQueryException("AI referenced unknown field: bogus"));

        try (DataApeServer server = new DataApeServer(new DataApeServer.ConfigUtil(config), mongo, ai)) {
            int port = server.start(0);
            HttpClient client = HttpClient.newBuilder().cookieHandler(new CookieManager()).build();

            HttpResponse<String> unauthenticated = request(client, port, "POST",
                    "/ai/query/example/sample", "{\"prompt\":\"find AAP\"}");
            assertEquals(401, unauthenticated.statusCode());
            verify(ai, never()).generateQuery(anyString(), anyString(), anyMap(), anyString());

            HttpResponse<String> connected = request(client, port, "POST",
                    "/connect", "{\"cstr\":\"mongodb://host/example\"}");
            assertEquals(200, connected.statusCode());
            assertTrue(new ObjectMapper().readTree(connected.body()).get("aiEnabled").asBoolean());

            HttpResponse<String> ok = request(client, port, "POST",
                    "/ai/query/example/sample", "{\"prompt\":\"find AAP\"}");
            assertEquals(200, ok.statusCode());
            JsonNode okJson = new ObjectMapper().readTree(ok.body());
            assertEquals("AAP", okJson.get("select").get(0).get("val").asText());
            assertFalse(okJson.get("select").get(1).has("val"));
            assertEquals("-1", okJson.get("sort").get(0).get("dir").asText());
            assertEquals("Filter symbol = AAP where price exists", okJson.get("explanation").asText());

            assertEquals(429, request(client, port, "POST",
                    "/ai/query/example/sample", "{\"prompt\":\"quota\"}").statusCode());
            assertEquals(503, request(client, port, "POST",
                    "/ai/query/example/sample", "{\"prompt\":\"disabled\"}").statusCode());
            assertEquals(502, request(client, port, "POST",
                    "/ai/query/example/sample", "{\"prompt\":\"bad-ai\"}").statusCode());
            assertEquals(400, request(client, port, "POST",
                    "/ai/query/example/sample", "{}").statusCode());
        }
    }

    private static HttpResponse<String> write(HttpClient client, int port, String body, String origin, String token)
            throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/save/example/sample"))
                .header("Content-Type", "application/json").header("Origin", origin)
                .header("X-Data-Ape-CSRF", token).PUT(HttpRequest.BodyPublishers.ofString(body)).build();
        return client.send(request, HttpResponse.BodyHandlers.ofString());
    }

    private static HttpResponse<String> request(HttpClient client, int port, String method, String path, String body)
            throws Exception {
        var builder = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path));
        if ("GET".equals(method)) {
            builder.GET();
        } else {
            builder.header("Content-Type", "application/json")
                    .method(method, HttpRequest.BodyPublishers.ofString(body));
        }
        return client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }
}
