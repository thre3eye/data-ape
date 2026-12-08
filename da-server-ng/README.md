# Data-Ape Server NG

## Status and motivation

`da-server-ng` is the Data-Ape server and embedded JavalinVue (Vue 3) web UI, intended for development and the explicitly approved LAN deployment. It retains the legacy read response shapes while fixing the unfiltered-page bug. The retired Angular frontend (`da-frontend-ng`) and legacy modules remain available in Git history.

This is not ready for exposure to untrusted users. Writes are disabled by default but enabled explicitly in the LAN Compose deployment. Application-level authentication, TLS, effective network egress enforcement, and production deployment controls remain open.

## Architecture and dependencies

| Component | Responsibility |
| :--- | :--- |
| `DataApeServer` | Javalin routes, JavalinVue UI serving, static-file configuration, HTTP sessions, configuration reload and shutdown. |
| `MongoDriver` | One MongoDB client and metadata cache per session, connection discovery, filtered reads, guarded replacements, transactional archival deletes, expiration and cleanup. |
| `JsonHelper` | Validates legacy selection, sorting and pagination; converts supported predicates to BSON. |
| `AiQueryService` | Optional Gemini Flash-Lite REST client translating plain-English prompts into validated `select`/`sort` clauses using only collection `fieldMap` metadata (no row data). |

The service targets Java 25 and uses Javalin 7.2.4 (with `JavalinVuePlugin` and `org.webjars.npm:vue:3.5.45`), MongoDB sync driver 5.14.0, Jackson 2.22.3, Commons Configuration 2.15.1 with Commons BeanUtils 1.11.0 for properties-file loading, and Logback 1.6.6. The direct driver dependency pins the server's MongoDB version; the resolved driver, core and BSON artifacts must remain version-aligned. `JsonHelper` builds every predicate with the driver's `Filters`; text predicates quote user input with `Pattern.quote` and match case-insensitively. The server creates its MongoDB clients directly. The UI is served directly at `GET /` from classpath `vue/` and `static/` resources (plus a self-unregistering `GET /ngsw-worker.js` shim to clear legacy Angular service workers); optional table presets load from `/config/da-config.<db>.json` with fallback to `/config/da-config.json`.

The server has no AlphaTrade build or runtime dependency; all dependencies resolve from Maven Central. No Kafka or AlphaTrade services are required.

## HTTP and safety boundaries

* `POST /connect` accepts JSON `{"cstr":"mongodb://host:port/database"}` and returns `dbName`, `tables`, and `decimaldigits`. Standard `mongodb://` URIs require a database; SRV URIs are not supported. Raw `@` characters in the password are accepted and encoded before parsing; already encoded passwords remain supported. Other reserved credential characters still require URI encoding because they can be ambiguous with URI delimiters. Credentials in the URL query string are rejected. The legacy frontend sends the URI there, so it cannot connect unchanged.
* `POST /disconnect` requires `X-Data-Ape-Disconnect: 1`, closes the current session's MongoDB client and invalidates the HTTP session. The non-simple header prevents browser cross-origin requests unless a proxy or server grants CORS access; do not enable permissive credentialed CORS. This does not clear proxy Basic Auth credentials.
* `GET /tables/{database}` returns discovered collections and sampled field types. `GET /data/{database}/{table}` returns the legacy column-oriented data wrapper and accepts `select`, `sort`, `page`, `page_size`, and `count_total`.
* All `/tables`, `/data`, `/document`, `/save`, and `/delete` requests are restricted to the database selected in the session's `/connect` URI; requests for any other database are rejected with HTTP `400`.
* Writes default to disabled. When enabled, a successful connect returns a session-specific `writeToken`; every mutation must provide it in `X-Data-Ape-CSRF` and send the configured exact `Origin`. The token and origin check mitigate browser CSRF but are not user authentication or authorization. MongoDB credentials must have the necessary privileges.
* `GET /document/{database}/{table}/{id}` reads a complete document as canonical Extended JSON, refusing documents that cannot round-trip safely. `PUT /save/{database}/{table}` takes JSON containing `original` and `replacement` Extended JSON strings and replaces only if the stored document still matches the original. It never upserts and rejects an altered `_id`. The UI fetches the complete document rather than reconstructing it from sampled columns.
* `DELETE /delete/{database}/{table}/{id}` archives the document in the collection named by `mongo.deleted.prefix` + collection + `mongo.deleted.postfix` and deletes it in one transaction by default. A nonempty archive prefix or postfix is required. The default `dataape.delete.mode=transactional` requires a replica set or sharded cluster. An existing archive with the same `_id` causes failure rather than overwrite.
* Explicit `dataape.delete.mode=archive-first` supports standalone MongoDB but is **not atomic**. It reads the source, inserts an archive with majority and journal acknowledgement, conditionally deletes a matching source, and verifies its absence. If the delete is confirmed not to match and a source record remains, it attempts to remove the unchanged archive copy and reports failure. Unknown write or verification outcomes retain the archive for manual inspection; a cleanup failure is also reported. Concurrent writers, independent changes to the archive, process crashes and MongoDB document comparison semantics can still cause partial outcomes or races. Never assume an error means nothing changed: verify both collections. Keep verified backups.
* Editing and deletion support nonempty string and BSON ObjectId `_id` values. ObjectIds in table results use `{"$oid":"..."}` to preserve the complete identifier; document and delete requests use `?idType=objectId`. Without that parameter, an ID is always treated as a string, so matching hex text cannot select an ObjectId accidentally. Other ID types remain read-only.
* The server binds to `127.0.0.1` by default. `server.bind.host` can explicitly override that address; the container configuration uses `0.0.0.0` to accept Docker-published traffic. Loopback alone is not authentication.
* `mongo.allowed.hosts` must list every exact URI seed host and port. It is not a security boundary against DNS rebinding or replica-set discovery of other hosts; enforce egress independently and do not assume it authorizes a user or database.
* Invalid filters are rejected rather than ignored. Pages are one-based, page size is limited to 200, and offsets must fit the MongoDB driver's integer API. `querySize=-1` means counting was disabled; `dataSize` reflects the fetched rows. Counts and reads are separate operations, not an atomic snapshot.
* Optional AI query helper (`POST /ai/query/{database}/{table}`): disabled by default (`ai.query.enabled=false`). When enabled with a Gemini API key (loaded from `ai.secrets.file` or `DA_GEMINI_API_KEY` and sent via `X-goog-api-key`), it sends only the collection name, sampled `fieldMap`, current timestamp, optional database/table `"aiHints"` from `da-config.<db>.json` / `da-config.json` (capped at 2000 characters), and prompt to Gemini, validates the returned clauses against `fieldMap` and `JsonHelper`, enforces a daily cap (`ai.query.maxDailyCalls`), and populates the UI filter/sort controls for manual review without auto-executing.
* Per-session locks protect clients from reconnect or expiry during reads. A candidate replaces an existing client only after discovery succeeds. These safeguards do not replace authentication or MongoDB role restrictions.

## Configuration and running

`DataApeServer` accepts one argument: a comma-separated list of properties files, with later files taking precedence. Configuration reloads every 30 seconds; static-file mappings and the listen port are selected at startup.

```properties
server.port=4100
mongo.allowed.hosts=127.0.0.1:27017
mongo.field.scan.limit=2500
session.timeout.interval=900
session.cleanup.interval=900
ui.decimaldigits=2
dataape.write.enabled=false
# Required when writes are enabled; use the browser-facing origin.
dataape.write.origin=http://localhost:4200
```

Only use explicitly approved isolated targets. Optional `server.config.files`/`server.config.path` configure the external static directory (in containers, `/docker-data/data-ape/config/web`) and hosted path (`/config`) for `da-config.<db>.json` / `da-config.json` UI presets. Both database entries (`database[].aiHints`) and table entries (`database[].tables[].aiHints`) may define an optional `"aiHints"` string appended to the AI query helper's system instruction. Keep credentials out of configuration committed to source control.

The main class is `com.isoplane.dataape.ng.DataApeServer`. Maven's ordinary package output is a thin JAR, not a self-contained executable distribution; running it requires its runtime dependencies on the classpath.

For the VS Code launch configuration, copy `dev.properties.example` to `.local/server.properties` at the repository root and adjust the allowed MongoDB host for your isolated development environment. The `.local/` directory is ignored by Git; do not commit credentials. The example uses loopback and leaves writes disabled.

## Container

Build the server (including the embedded JavalinVue UI), copy runtime dependencies, then build the image from the Data-Ape repository root:

```bash
cd da-server-ng
mvn clean package org.apache.maven.plugins:maven-dependency-plugin:3.2.0:copy-dependencies -DincludeScope=runtime
cd ..
docker build -f da-server-ng/Dockerfile -t da-server-ng:1.0.0-SNAPSHOT .
```

The image includes the JavalinVue UI (Vue 3 via WebJar) and the Eclipse Temurin `25.0.5_8` Java 25 runtime. Its command reads the existing legacy properties file first and then `container.properties`, so the image's listener, config-file paths and allowed-target setting take precedence. `JAVA_TOOL_OPTIONS` supplies `da.mongo.allowed.hosts`; the checked-in Compose file sets it to `mongo-db:27017`. It explicitly enables writes with `dataape.write.enabled=true`, sets `dataape.write.origin=http://ape.lan.isoplane.com`, and opts into the non-atomic `dataape.delete.mode=archive-first` for the standalone deployment. These system properties override the corresponding properties-file settings. Set the write flag to `false` and recreate the container to return to read-only mode. Adjust targets and origin without putting credentials in the Compose file. The existing Data-Ape configuration mount is read-only; this does not restrict MongoDB writes. Logs go to container output.

The Compose service is capped at 1 GiB. JVM options set the heap to 128 MiB initial / 768 MiB maximum, enable compact object headers, request periodic G1 collection every five minutes, and cap direct memory at 64 MiB. Keep the maximum heap below the container memory limit to leave room for metaspace, thread stacks, direct buffers and other native allocations. Validate any changes against observed workload and container memory, rather than copying the gateway's larger limits.

Compose does not publish a host port. Caddy reaches the service on `alphatrade_net` at its **container port** 4100, not the former host port 888. Add this site to the Caddy stack and redeploy that stack:

```caddyfile
http://ape.lan.isoplane.com {
    import lan_protected
    reverse_proxy data-ape-ng:4100 {
        header_up -Authorization
    }
}
```

The existing `lan_protected` policy exempts `192.168.8.188` from basic authentication. HTTP does not encrypt either basic-auth credentials or MongoDB connection strings; use only on a trusted network. Removing the host port prevents direct host-port bypass, but other containers on `alphatrade_net` can still reach Data-Ape directly. Caddy does not supply MongoDB egress enforcement, and the backend does not verify the proxy identity.

Existing browsers may retain an old service worker when reusing an origin; verify the UI after cutover and clear site data if an old frontend remains active. Retain the legacy container/image and its previous Compose definition for rollback. Portainer must be pointed to the updated Data-Ape repository file and redeployed separately; a redeploy of the old stack can restore the legacy service.

For the retained legacy container on this Docker host, an operator can roll back without deleting either container:

```bash
docker update --restart=no data-ape-ng
docker stop data-ape-ng
docker start data-ape
```

The retained legacy container currently has restart policy `no`; set the desired policy separately if needed. To reach it through Caddy after rollback, change the upstream to `data-ape:4100` and redeploy the Caddy stack. Rolling back the application does not undo database writes; use verified backups to recover data. Portainer's Data-Ape stack definition must also be coordinated with the desired version, or a later redeploy may undo the rollback. The local image and uncommitted repository changes are not a durable release artifact.

## Build and verification

With JDK 25 or later:

```bash
cd da-server-ng
mvn test
mvn package
```

The read integration tests are skipped unless `DA_NG_TEST_MONGO_HOST` is explicitly supplied. They do not provision or clean a database. Only use a disposable, isolated MongoDB instance containing synthetic database `da_ng_fixture`, collection `sample`, with exactly these documents: `{"_id":"one","name":"Alpha","score":10}` and `{"_id":"two","name":"Beta","score":20}`. Then run:

```bash
DA_NG_TEST_MONGO_HOST=127.0.0.1:27017 mvn -Dtest=MongoDriverIntegrationTest test
```

The write integration test uses `DA_NG_TEST_MONGO_WRITE_HOST` and **creates and drops** `da_ng_write_fixture`; point it only at a disposable replica set:

```bash
DA_NG_TEST_MONGO_WRITE_HOST=127.0.0.1:27017 mvn -Dtest=MongoDriverIntegrationTest#replacesOnlyUnchangedDocumentsAndArchivesDeletesAtomically test
```

Substitute approved fixture hosts and ports; never point these tests at shared or production databases. The write test covers BSON preservation, stale edits, archival deletes and archive failure rollback. It does not establish full authorization, failover or production-readiness coverage. Remaining migration and release gates are tracked in AlphaTrade ADR-39.

The standalone integration test uses `DA_NG_TEST_MONGO_STANDALONE_HOST` and **creates and drops** `da_ng_standalone_fixture`. Point it only at a disposable standalone instance:

```bash
DA_NG_TEST_MONGO_STANDALONE_HOST=127.0.0.1:27017 mvn -Dtest=MongoDriverIntegrationTest#archivesFirstOnAnIsolatedStandaloneAndRejectsArchiveConflicts test
```
