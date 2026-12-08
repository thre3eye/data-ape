package com.isoplane.dataape.ng;

import java.io.BufferedReader;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.regex.Pattern;

import org.apache.commons.configuration2.Configuration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Translates natural-language query prompts into validated Data-Ape select and sort
 * specifications using Google Gemini REST API. Only collection name, field metadata,
 * and the user prompt are sent; database rows and credentials are never included.
 */
public class AiQueryService {
    private static final Logger LOG = LoggerFactory.getLogger(AiQueryService.class);
    private static final ObjectMapper MAPPER = new ObjectMapper();

    static final String DEFAULT_MODEL = "gemini-flash-lite-latest";
    static final String DEFAULT_BASE_URL = "https://generativelanguage.googleapis.com/v1beta";
    static final int DEFAULT_MAX_DAILY_CALLS = 200;
    static final int DEFAULT_TIMEOUT_MS = 15_000;
    static final int MAX_PROMPT_LENGTH = 500;
    static final int MAX_AI_HINTS_LENGTH = 2000;
    static final ZoneId DEFAULT_ZONE = ZoneId.of("America/New_York");

    private static final Pattern SAFE_DB_NAME = Pattern.compile("[A-Za-z0-9._-]+");

    private static final List<String> VALID_OPERATORS = List.of(
            "gt", "gte", "eq", "ne", "lte", "lt", "stw", "ctn", "excl", "endw", "exst", "nxst");
    private static final Set<String> NO_VAL_OPERATORS = Set.of("exst", "nxst");
    private static final Set<String> TEXT_OPERATORS = Set.of("stw", "ctn", "excl", "endw");

    private final Supplier<Configuration> config;
    private final HttpClient httpClient;
    private final Clock clock;
    private final Function<String, String> envLookup;
    private final Object quotaLock = new Object();

    private LocalDate counterDate;
    private int dailyCalls;

    /**
     * Creates an AI query service backed by the supplied configuration snapshot.
     *
     * @param config configuration supplier (re-read on each call)
     */
    public AiQueryService(Supplier<Configuration> config) {
        this(config,
                HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build(),
                Clock.system(DEFAULT_ZONE),
                System::getenv);
    }

    AiQueryService(Supplier<Configuration> config, HttpClient httpClient, Clock clock,
            Function<String, String> envLookup) {
        this.config = config;
        this.httpClient = httpClient;
        this.clock = clock;
        this.envLookup = envLookup;
    }

    /**
     * Returns whether AI query translation is enabled and has a non-blank API key.
     */
    public boolean isEnabled() {
        Configuration cfg = config.get();
        if (cfg == null || !cfg.getBoolean("ai.query.enabled", false)) {
            return false;
        }
        return resolveApiKey(cfg) != null;
    }

    /**
     * Translates a plain-English query prompt into validated select and sort clauses.
     *
     * @param table collection name
     * @param fieldMap sampled field names mapped to BSON types
     * @param prompt natural-language query description (max 500 characters)
     * @return validated select/sort clauses and explanation
     */
    public AiQueryResult generateQuery(String table, Map<String, String> fieldMap, String prompt) {
        return generateQuery(null, table, fieldMap, prompt);
    }

    /**
     * Translates a plain-English query prompt into validated select and sort clauses,
     * optionally enriching the system instruction with database/table hints from
     * {@code da-config.<db>.json} or {@code da-config.json}.
     *
     * @param database database name (nullable)
     * @param table collection name
     * @param fieldMap sampled field names mapped to BSON types
     * @param prompt natural-language query description (max 500 characters)
     * @return validated select/sort clauses and explanation
     */
    public AiQueryResult generateQuery(String database, String table, Map<String, String> fieldMap, String prompt) {
        if (table == null || table.isBlank()) {
            throw new IllegalArgumentException("Table name is required");
        }
        if (fieldMap == null) {
            throw new IllegalArgumentException("Field metadata is required");
        }
        if (prompt == null || prompt.isBlank()) {
            throw new IllegalArgumentException("Query prompt is required");
        }
        String trimmedPrompt = prompt.trim();
        if (trimmedPrompt.length() > MAX_PROMPT_LENGTH) {
            throw new IllegalArgumentException("Query prompt must be " + MAX_PROMPT_LENGTH + " characters or fewer");
        }

        Configuration cfg = config.get();
        if (cfg == null || !cfg.getBoolean("ai.query.enabled", false)) {
            throw new AiDisabledException("AI query helper is disabled");
        }
        String apiKey = resolveApiKey(cfg);
        if (apiKey == null) {
            throw new AiDisabledException("AI query helper is not configured");
        }

        consumeDailyQuota(cfg);

        String model = cfg.getString("ai.gemini.model", DEFAULT_MODEL);
        model = (model == null || model.isBlank()) ? DEFAULT_MODEL : model.trim();
        String baseUrl = cfg.getString("ai.gemini.baseUrl", DEFAULT_BASE_URL);
        baseUrl = (baseUrl == null || baseUrl.isBlank())
                ? DEFAULT_BASE_URL
                : baseUrl.trim().replaceAll("/+$", "");
        int timeoutMs = Math.max(1000, cfg.getInt("ai.query.timeoutMs", DEFAULT_TIMEOUT_MS));

        String trimmedTable = table.trim();
        String aiHints = loadAiHints(cfg, database, trimmedTable);
        String payload = buildRequestBody(trimmedTable, fieldMap, trimmedPrompt, aiHints);
        String endpoint = baseUrl + "/models/" + URLEncoder.encode(model, StandardCharsets.UTF_8) + ":generateContent";

        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(endpoint))
                .timeout(Duration.ofMillis(timeoutMs))
                .header("Content-Type", "application/json; charset=UTF-8")
                .header("X-goog-api-key", apiKey)
                .POST(HttpRequest.BodyPublishers.ofString(payload, StandardCharsets.UTF_8))
                .build();

        final HttpResponse<String> response;
        try {
            response = httpClient.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new AiQueryException("AI query request was interrupted", ex);
        } catch (IOException ex) {
            LOG.warn("AI query HTTP request failed: {}", ex.getClass().getSimpleName());
            throw new AiQueryException("Unable to reach AI service", ex);
        }

        if (response.statusCode() < 200 || response.statusCode() >= 300) {
            LOG.warn("Gemini API returned HTTP {}", response.statusCode());
            throw new AiQueryException("AI service returned HTTP " + response.statusCode());
        }

        return parseAndValidateResponse(response.body(), fieldMap);
    }

    private void consumeDailyQuota(Configuration cfg) {
        int maxDaily = Math.max(0, cfg.getInt("ai.query.maxDailyCalls", DEFAULT_MAX_DAILY_CALLS));
        synchronized (quotaLock) {
            LocalDate today = LocalDate.now(clock);
            if (!today.equals(counterDate)) {
                counterDate = today;
                dailyCalls = 0;
            }
            if (dailyCalls >= maxDaily) {
                throw new AiQuotaExceededException("Daily AI query quota (" + maxDaily + ") exceeded");
            }
            dailyCalls++;
        }
    }

    private String resolveApiKey(Configuration cfg) {
        String secretsPath = cfg.getString("ai.secrets.file", "");
        if (secretsPath != null && !secretsPath.isBlank()) {
            Path path = Path.of(secretsPath.trim());
            if (Files.isRegularFile(path)) {
                Properties props = new Properties();
                try (BufferedReader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
                    props.load(reader);
                    String fromFile = props.getProperty("ai.gemini.apiKey");
                    if (fromFile != null && !fromFile.isBlank()) {
                        return fromFile.trim();
                    }
                } catch (IOException ex) {
                    LOG.warn("Unable to read AI secrets file: {}", ex.getClass().getSimpleName());
                }
            }
        }
        String direct = cfg.getString("ai.gemini.apiKey", "");
        if (direct != null && !direct.isBlank()) {
            return direct.trim();
        }
        if (envLookup != null) {
            String fromEnv = envLookup.apply("DA_GEMINI_API_KEY");
            if (fromEnv != null && !fromEnv.isBlank()) {
                return fromEnv.trim();
            }
        }
        return null;
    }

    /**
     * Loads optional database-level and table-level {@code aiHints} from
     * {@code da-config.<database>.json} (falling back to {@code da-config.json}) in
     * {@code server.config.files}. Missing or malformed files are silently ignored.
     */
    String loadAiHints(Configuration cfg, String database, String table) {
        if (cfg == null || database == null || database.isBlank() || table == null || table.isBlank()) {
            return null;
        }
        String configDirProp = cfg.getString("server.config.files", "");
        if (configDirProp == null || configDirProp.isBlank()) {
            return null;
        }
        Path configDir;
        try {
            configDir = Path.of(configDirProp.trim()).normalize();
        } catch (RuntimeException ex) {
            return null;
        }
        if (!Files.isDirectory(configDir)) {
            return null;
        }

        String db = database.trim();
        String tbl = table.trim();

        if (SAFE_DB_NAME.matcher(db).matches()) {
            Path dbSpecific = configDir.resolve("da-config." + db + ".json").normalize();
            if (dbSpecific.startsWith(configDir) && configDir.equals(dbSpecific.getParent())
                    && Files.isRegularFile(dbSpecific)) {
                AiHintsMatch match = extractAiHintsFromFile(dbSpecific, db, tbl);
                if (match.databaseMatched()) {
                    return match.combinedHints();
                }
            }
        }

        Path fallback = configDir.resolve("da-config.json").normalize();
        if (fallback.startsWith(configDir) && Files.isRegularFile(fallback)) {
            AiHintsMatch match = extractAiHintsFromFile(fallback, db, tbl);
            if (match.databaseMatched()) {
                return match.combinedHints();
            }
        }
        return null;
    }

    private AiHintsMatch extractAiHintsFromFile(Path file, String database, String table) {
        final JsonNode root;
        try {
            root = MAPPER.readTree(file.toFile());
        } catch (IOException | RuntimeException ex) {
            LOG.debug("Ignoring unreadable or malformed config file for AI hints: {}", file.getFileName());
            return new AiHintsMatch(false, null);
        }
        if (root == null || !root.isObject()) {
            return new AiHintsMatch(false, null);
        }
        JsonNode databases = root.get("database");
        if (databases == null || !databases.isArray()) {
            return new AiHintsMatch(false, null);
        }
        for (JsonNode dbNode : databases) {
            if (!dbNode.isObject() || !database.equals(dbNode.path("id").asText(null))) {
                continue;
            }
            String dbHint = readOptionalHint(dbNode.get("aiHints"));
            String tableHint = null;
            JsonNode tables = dbNode.get("tables");
            if (tables != null && tables.isArray()) {
                for (JsonNode tblNode : tables) {
                    if (tblNode.isObject() && table.equals(tblNode.path("id").asText(null))) {
                        tableHint = readOptionalHint(tblNode.get("aiHints"));
                        break;
                    }
                }
            }
            return new AiHintsMatch(true, combineHints(dbHint, tableHint));
        }
        return new AiHintsMatch(false, null);
    }

    private static String readOptionalHint(JsonNode node) {
        if (node == null || !node.isTextual()) {
            return null;
        }
        String trimmed = node.textValue().trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static String combineHints(String dbHint, String tableHint) {
        if (dbHint == null && tableHint == null) {
            return null;
        }
        String combined;
        if (dbHint != null && tableHint != null) {
            combined = dbHint + "\n" + tableHint;
        } else {
            combined = dbHint != null ? dbHint : tableHint;
        }
        if (combined.length() > MAX_AI_HINTS_LENGTH) {
            combined = combined.substring(0, MAX_AI_HINTS_LENGTH);
        }
        return combined;
    }

    private record AiHintsMatch(boolean databaseMatched, String combinedHints) {
    }

    private String buildRequestBody(String table, Map<String, String> fieldMap, String prompt, String aiHints) {
        try {
            String fieldsJson = MAPPER.writeValueAsString(fieldMap);
            Instant now = clock.instant();
            String basePrompt = """
                    You translate plain-English queries into Data-Ape filter and sort JSON.
                    Collection: %s
                    Current time (ISO-8601): %s
                    Current epoch milliseconds: %d
                    Fields and BSON types (fieldMap): %s

                    Allowed select operators (exact codes only):
                    gt (>), gte (>=), eq (=), ne (!=), lte (<=), lt (<),
                    stw (starts with, case-insensitive string), ctn (contains, case-insensitive string),
                    excl (excludes, case-insensitive string), endw (ends with, case-insensitive string),
                    exst (field exists; omit val), nxst (field does not exist; omit val).

                    Allowed sort directions: "1" (ascending), "-1" (descending).

                    Rules:
                    - Use ONLY field names present verbatim in fieldMap. Never invent or guess field names.
                    - Never use MongoDB $ operators (such as $gte or $regex).
                    - Omit val when op is exst or nxst.
                    - For int, long, or double fields (including epoch-ms timestamps), output numeric values.
                    - Return concise 1-sentence explanation summarizing the query.
                    """.formatted(table, now.toString(), now.toEpochMilli(), fieldsJson);

            String systemPrompt = (aiHints != null && !aiHints.isBlank())
                    ? basePrompt + "\nDomain hints:\n" + aiHints + "\n"
                    : basePrompt;

            Map<String, Object> body = new LinkedHashMap<>();
            body.put("system_instruction", Map.of("parts", List.of(Map.of("text", systemPrompt))));
            body.put("contents", List.of(Map.of(
                    "role", "user",
                    "parts", List.of(Map.of("text", prompt)))));

            Map<String, Object> genConfig = new LinkedHashMap<>();
            genConfig.put("temperature", 0.1);
            genConfig.put("responseMimeType", "application/json");
            genConfig.put("responseSchema", responseSchema());
            body.put("generationConfig", genConfig);

            return MAPPER.writeValueAsString(body);
        } catch (JsonProcessingException ex) {
            throw new AiQueryException("Failed to serialize AI request", ex);
        }
    }

    private static Map<String, Object> responseSchema() {
        Map<String, Object> selectItemProps = new LinkedHashMap<>();
        selectItemProps.put("key", Map.of("type", "STRING"));
        selectItemProps.put("op", Map.of("type", "STRING", "enum", VALID_OPERATORS));
        selectItemProps.put("val", Map.of("type", "STRING", "nullable", true));

        Map<String, Object> selectItem = new LinkedHashMap<>();
        selectItem.put("type", "OBJECT");
        selectItem.put("properties", selectItemProps);
        selectItem.put("required", List.of("key", "op"));

        Map<String, Object> sortItemProps = new LinkedHashMap<>();
        sortItemProps.put("key", Map.of("type", "STRING"));
        sortItemProps.put("dir", Map.of("type", "STRING", "enum", List.of("1", "-1")));

        Map<String, Object> sortItem = new LinkedHashMap<>();
        sortItem.put("type", "OBJECT");
        sortItem.put("properties", sortItemProps);
        sortItem.put("required", List.of("key", "dir"));

        Map<String, Object> rootProps = new LinkedHashMap<>();
        rootProps.put("select", Map.of("type", "ARRAY", "items", selectItem));
        rootProps.put("sort", Map.of("type", "ARRAY", "items", sortItem));
        rootProps.put("explanation", Map.of("type", "STRING"));

        Map<String, Object> schema = new LinkedHashMap<>();
        schema.put("type", "OBJECT");
        schema.put("properties", rootProps);
        schema.put("required", List.of("select", "sort", "explanation"));
        return schema;
    }

    private AiQueryResult parseAndValidateResponse(String responseBody, Map<String, String> fieldMap) {
        final JsonNode root;
        try {
            root = MAPPER.readTree(responseBody);
        } catch (JsonProcessingException ex) {
            throw new AiQueryException("AI service returned invalid JSON envelope", ex);
        }

        JsonNode candidates = root.path("candidates");
        if (!candidates.isArray() || candidates.isEmpty()) {
            throw new AiQueryException("AI service returned no candidates");
        }
        StringBuilder textOut = new StringBuilder();
        JsonNode parts = candidates.get(0).path("content").path("parts");
        if (parts.isArray()) {
            for (JsonNode part : parts) {
                if (part.has("text")) {
                    textOut.append(part.path("text").asText());
                }
            }
        }
        String cleanJson = extractJsonObject(textOut.toString());

        final JsonNode generated;
        try {
            generated = MAPPER.readTree(cleanJson);
        } catch (JsonProcessingException ex) {
            throw new AiQueryException("AI returned invalid query JSON", ex);
        }
        if (generated == null || !generated.isObject()) {
            throw new AiQueryException("AI returned a non-object query payload");
        }

        List<SelectClause> selectClauses = parseSelectClauses(generated.get("select"), fieldMap);
        List<SortClause> sortClauses = parseSortClauses(generated.get("sort"), fieldMap);
        String explanation = generated.path("explanation").asText("").trim();

        validateWithJsonHelper(selectClauses, sortClauses);
        return new AiQueryResult(
                Collections.unmodifiableList(selectClauses),
                Collections.unmodifiableList(sortClauses),
                explanation);
    }

    private static List<SelectClause> parseSelectClauses(JsonNode selectNode, Map<String, String> fieldMap) {
        if (selectNode == null || selectNode.isNull()) {
            return List.of();
        }
        if (!selectNode.isArray()) {
            throw new AiQueryException("AI select field must be an array");
        }
        List<SelectClause> result = new ArrayList<>(selectNode.size());
        for (JsonNode item : selectNode) {
            if (!item.isObject()) {
                throw new AiQueryException("AI select entry must be an object");
            }
            String key = item.path("key").asText("");
            if (key.isBlank() || !fieldMap.containsKey(key)) {
                throw new AiQueryException("AI referenced unknown field: " + key);
            }
            String op = item.path("op").asText("");
            if (op.isBlank()) {
                throw new AiQueryException("AI select operator is missing");
            }
            if (NO_VAL_OPERATORS.contains(op)) {
                result.add(new SelectClause(key, op, null));
                continue;
            }
            JsonNode valNode = item.get("val");
            if (valNode == null || valNode.isNull() || valNode.isContainerNode()) {
                throw new AiQueryException("AI select value is missing for operator: " + op);
            }
            Object coerced = coerceValue(valNode, op, fieldMap.get(key));
            result.add(new SelectClause(key, op, coerced));
        }
        return result;
    }

    private static Object coerceValue(JsonNode valNode, String op, String bsonType) {
        if (TEXT_OPERATORS.contains(op)) {
            return valNode.asText();
        }
        if ("int".equals(bsonType)) {
            if (valNode.isIntegralNumber()) {
                long v = valNode.longValue();
                if (v >= Integer.MIN_VALUE && v <= Integer.MAX_VALUE) {
                    return (int) v;
                }
                return v;
            }
            if (valNode.isTextual()) {
                try {
                    long v = Long.parseLong(valNode.textValue().trim());
                    if (v >= Integer.MIN_VALUE && v <= Integer.MAX_VALUE) {
                        return (int) v;
                    }
                    return v;
                } catch (NumberFormatException ex) {
                    throw new AiQueryException("AI returned non-integer value for int field");
                }
            }
            throw new AiQueryException("AI returned incompatible value for int field");
        }
        if ("long".equals(bsonType)) {
            if (valNode.isIntegralNumber()) {
                return valNode.longValue();
            }
            if (valNode.isTextual()) {
                try {
                    return Long.parseLong(valNode.textValue().trim());
                } catch (NumberFormatException ex) {
                    throw new AiQueryException("AI returned non-long value for long field");
                }
            }
            throw new AiQueryException("AI returned incompatible value for long field");
        }
        if ("double".equals(bsonType) || "decimal".equals(bsonType)) {
            if (valNode.isNumber()) {
                return valNode.doubleValue();
            }
            if (valNode.isTextual()) {
                try {
                    double parsed = Double.parseDouble(valNode.textValue().trim());
                    if (!Double.isFinite(parsed)) {
                        throw new AiQueryException("AI returned non-finite double value");
                    }
                    return parsed;
                } catch (NumberFormatException ex) {
                    throw new AiQueryException("AI returned non-numeric value for double field");
                }
            }
            throw new AiQueryException("AI returned incompatible value for double field");
        }
        if ("bool".equals(bsonType)) {
            if (valNode.isBoolean()) {
                return valNode.booleanValue();
            }
            if (valNode.isTextual()) {
                String text = valNode.textValue().trim();
                if ("true".equalsIgnoreCase(text) || "false".equalsIgnoreCase(text)) {
                    return Boolean.parseBoolean(text);
                }
            }
            throw new AiQueryException("AI returned non-boolean value for bool field");
        }
        if ("string".equals(bsonType)) {
            return valNode.asText();
        }
        if (valNode.isBoolean()) {
            return valNode.booleanValue();
        }
        if (valNode.isNumber()) {
            return valNode.numberValue();
        }
        return valNode.textValue();
    }

    private static List<SortClause> parseSortClauses(JsonNode sortNode, Map<String, String> fieldMap) {
        if (sortNode == null || sortNode.isNull()) {
            return List.of();
        }
        if (!sortNode.isArray()) {
            throw new AiQueryException("AI sort field must be an array");
        }
        List<SortClause> result = new ArrayList<>(sortNode.size());
        for (JsonNode item : sortNode) {
            if (!item.isObject()) {
                throw new AiQueryException("AI sort entry must be an object");
            }
            String key = item.path("key").asText("");
            if (key.isBlank() || !fieldMap.containsKey(key)) {
                throw new AiQueryException("AI referenced unknown sort field: " + key);
            }
            String dir = item.path("dir").asText("");
            result.add(new SortClause(key, dir));
        }
        return result;
    }

    private static void validateWithJsonHelper(List<SelectClause> select, List<SortClause> sort) {
        try {
            String selectJson = MAPPER.writeValueAsString(select);
            String sortJson = MAPPER.writeValueAsString(sort);
            JsonHelper.parseQuery(Map.of("select", selectJson, "sort", sortJson));
        } catch (JsonProcessingException ex) {
            throw new AiQueryException("Failed to serialize AI query for validation", ex);
        } catch (IllegalArgumentException ex) {
            throw new AiQueryException("AI generated an invalid query: " + ex.getMessage(), ex);
        }
    }

    static String extractJsonObject(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new AiQueryException("AI returned an empty response");
        }
        String s = raw.trim();
        if (s.startsWith("```")) {
            int firstNl = s.indexOf('\n');
            if (firstNl > 0) {
                s = s.substring(firstNl + 1);
            }
            int lastFence = s.lastIndexOf("```");
            if (lastFence >= 0) {
                s = s.substring(0, lastFence);
            }
            s = s.trim();
        }
        int start = s.indexOf('{');
        int end = s.lastIndexOf('}');
        if (start >= 0 && end > start) {
            return s.substring(start, end + 1).trim();
        }
        return s;
    }

    /** Single filter predicate compatible with Data-Ape's select array. */
    public record SelectClause(String key, String op,
            @JsonInclude(JsonInclude.Include.NON_NULL) Object val) {
    }

    /** Single sort specification compatible with Data-Ape's sort array. */
    public record SortClause(String key, String dir) {
    }

    /** Validated AI query translation result. */
    public record AiQueryResult(List<SelectClause> select, List<SortClause> sort, String explanation) {
    }

    /** Thrown when AI query translation is disabled or missing credentials. */
    public static class AiDisabledException extends RuntimeException {
        public AiDisabledException(String message) {
            super(message);
        }
    }

    /** Thrown when the configured daily AI call budget has been reached. */
    public static class AiQuotaExceededException extends RuntimeException {
        public AiQuotaExceededException(String message) {
            super(message);
        }
    }

    /** Thrown when the upstream AI call fails or returns invalid/disallowed query output. */
    public static class AiQueryException extends RuntimeException {
        public AiQueryException(String message) {
            super(message);
        }

        public AiQueryException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
