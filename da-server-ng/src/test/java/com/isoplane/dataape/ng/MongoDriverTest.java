package com.isoplane.dataape.ng;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import org.apache.commons.configuration2.BaseConfiguration;
import org.junit.jupiter.api.Test;

import com.mongodb.client.MongoClient;
import com.mongodb.client.MongoDatabase;
import com.mongodb.client.ListCollectionNamesIterable;
import com.mongodb.ConnectionString;

class MongoDriverTest {
    @Test
    void reconnectFailurePreservesOldClientAndExpiryClosesIt() {
        MongoClient oldClient = client();
        MongoClient failedClient = mock(MongoClient.class);
        when(failedClient.getDatabase("example")).thenThrow(new IllegalStateException("synthetic failure"));
        AtomicInteger created = new AtomicInteger();
        BaseConfiguration config = config();
        try (MongoDriver driver = new MongoDriver(config,
                uri -> created.getAndIncrement() == 0 ? oldClient : failedClient)) {
            driver.updateSession("a", Long.MAX_VALUE);
            assertEquals("example", driver.connect("a", "mongodb://fixture:27017/example").name);
            assertThrows(IllegalStateException.class,
                    () -> driver.connect("a", "mongodb://fixture:27017/example"));
            verify(failedClient).close();
            verify(oldClient, never()).close();
            assertEquals("example", driver.getTables("a", "example").name);
            driver.updateSession("a", 0);
            driver.cleanSessions();
            verify(oldClient).close();
            assertThrows(MongoDriver.DADatabaseConnectionException.class, () -> driver.getTables("a", "example"));
        }
    }

    @Test
    void separateSessionsOwnSeparateClientsAndTargetsMustBeAllowed() {
        MongoClient first = client();
        MongoClient second = client();
        AtomicInteger created = new AtomicInteger();
        try (MongoDriver driver = new MongoDriver(config(), uri -> created.getAndIncrement() == 0 ? first : second)) {
            driver.updateSession("a", Long.MAX_VALUE);
            driver.updateSession("b", Long.MAX_VALUE);
            driver.connect("a", "mongodb://fixture:27017/example");
            driver.connect("b", "mongodb://fixture:27017/example");
            assertThrows(IllegalArgumentException.class,
                    () -> driver.connect("a", "mongodb://not-allowed:27017/example"));
            driver.updateSession("a", 0);
            driver.cleanSessions();
            verify(first).close();
            verify(second, never()).close();
            assertEquals("example", driver.getTables("b", "example").name);
        }
        verify(second).close();
    }

    @Test
    void disconnectClosesOnlyTheSelectedSessionAndAllowsAReconnect() {
        MongoClient first = client();
        MongoClient second = client();
        MongoClient reconnected = client();
        AtomicInteger created = new AtomicInteger();
        var clients = List.of(first, second, reconnected);
        try (MongoDriver driver = new MongoDriver(config(), uri -> clients.get(created.getAndIncrement()))) {
            driver.updateSession("a", Long.MAX_VALUE);
            driver.updateSession("b", Long.MAX_VALUE);
            driver.connect("a", "mongodb://fixture:27017/example");
            driver.connect("b", "mongodb://fixture:27017/example");
            driver.disconnect("a");
            verify(first).close();
            verify(second, never()).close();
            assertThrows(MongoDriver.DADatabaseConnectionException.class, () -> driver.getTables("a", "example"));
            assertEquals("example", driver.getTables("b", "example").name);
            driver.updateSession("a", Long.MAX_VALUE);
            assertEquals("example", driver.connect("a", "mongodb://fixture:27017/example").name);
        }
        verify(reconnected).close();
    }

    @Test
    void acceptsRawAtSignsWithoutChangingEncodedPasswordsOrTargetChecks() {
        var parsed = new AtomicReference<ConnectionString>();
        try (MongoDriver driver = new MongoDriver(config(), uri -> {
            parsed.set(uri);
            return client();
        })) {
            driver.updateSession("a", Long.MAX_VALUE);
            driver.connect("a", "mongodb://user:one@two@three@fixture:27017/example?retryWrites=false");
            assertEquals("one@two@three", new String(parsed.get().getPassword()));
            assertEquals(List.of("fixture:27017"), parsed.get().getHosts());

            driver.connect("a", "mongodb://user:one%40two@fixture:27017/example?retryWrites=false");
            assertEquals("one@two", new String(parsed.get().getPassword()));
            assertThrows(IllegalArgumentException.class,
                    () -> driver.connect("a", "mongodb://user:one@two@not-allowed:27017/example"));
        }
    }

    @Test
    void operationsArePinnedToConnectedSessionDatabase() {
        MongoClient first = client("example");
        MongoClient second = client("second");
        AtomicInteger created = new AtomicInteger();
        var config = new BaseConfiguration();
        config.setProperty("mongo.allowed.hosts", List.of("127.0.0.1:27017"));
        config.setProperty("mongo.deleted.prefix", "deleted_");

        try (MongoDriver driver = new MongoDriver(config, uri -> created.getAndIncrement() == 0 ? first : second)) {
            driver.updateSession("a", Long.MAX_VALUE);
            assertEquals("example", driver.connect("a", "mongodb://127.0.0.1:27017/example").name);

            assertEquals("Database does not match connected session",
                    assertThrows(IllegalArgumentException.class, () -> driver.getTables("a", "other")).getMessage());
            assertEquals("Database does not match connected session",
                    assertThrows(IllegalArgumentException.class, () -> driver.getTables("a", null)).getMessage());
            assertEquals("Database does not match connected session",
                    assertThrows(IllegalArgumentException.class,
                            () -> driver.getData("a", "other", "sample", Map.of())).getMessage());
            assertEquals("Database does not match connected session",
                    assertThrows(IllegalArgumentException.class,
                            () -> driver.getDocument("a", "other", "sample", "one")).getMessage());
            assertEquals("Database does not match connected session",
                    assertThrows(IllegalArgumentException.class,
                            () -> driver.replaceDocument("a", "other", "sample", "{\"_id\":\"one\"}",
                                    "{\"_id\":\"one\",\"name\":\"updated\"}"))
                            .getMessage());
            assertEquals("Database does not match connected session",
                    assertThrows(IllegalArgumentException.class,
                            () -> driver.deleteDocument("a", "other", "sample", "one")).getMessage());
            verify(first, never()).getDatabase("other");

            assertEquals("second", driver.connect("a", "mongodb://127.0.0.1:27017/second").name);
            assertEquals("second", driver.getTables("a", "second").name);
            assertEquals("Database does not match connected session",
                    assertThrows(IllegalArgumentException.class, () -> driver.getTables("a", "example")).getMessage());
            assertEquals("Database does not match connected session",
                    assertThrows(IllegalArgumentException.class,
                            () -> driver.getData("a", "example", "sample", Map.of())).getMessage());
            assertEquals("Database does not match connected session",
                    assertThrows(IllegalArgumentException.class,
                            () -> driver.getDocument("a", "example", "sample", "one")).getMessage());
            assertEquals("Database does not match connected session",
                    assertThrows(IllegalArgumentException.class,
                            () -> driver.replaceDocument("a", "example", "sample", "{\"_id\":\"one\"}",
                                    "{\"_id\":\"one\",\"name\":\"updated\"}"))
                            .getMessage());
            assertEquals("Database does not match connected session",
                    assertThrows(IllegalArgumentException.class,
                            () -> driver.deleteDocument("a", "example", "sample", "one")).getMessage());
            verify(second, never()).getDatabase("example");
        }
    }

    private static BaseConfiguration config() {
        var config = new BaseConfiguration();
        config.setProperty("mongo.allowed.hosts", List.of("fixture:27017"));
        return config;
    }

    private static MongoClient client() {
        return client("example");
    }

    private static MongoClient client(String database) {
        MongoClient client = mock(MongoClient.class);
        MongoDatabase db = mock(MongoDatabase.class);
        ListCollectionNamesIterable names = mock(ListCollectionNamesIterable.class);
        when(client.getDatabase(database)).thenReturn(db);
        when(db.listCollectionNames()).thenReturn(names);
        when(names.into(any())).thenAnswer(invocation -> invocation.getArgument(0));
        return client;
    }
}
