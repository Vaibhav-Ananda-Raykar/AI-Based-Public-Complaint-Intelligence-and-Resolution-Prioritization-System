package com.publiccomplaint.ai;

import com.publiccomplaint.model.Category;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/**
 * Minimal verification harness for the OnlineAIProvider (Module 9).
 *
 * <p>Uses the JDK's built-in {@code com.sun.net.httpserver.HttpServer} on
 * localhost to exercise every documented error path WITHOUT credentials or
 * internet access. No real API key exists in this environment, so (per the
 * module spec) configuration-failure behavior is verified first and no real
 * network request is made.</p>
 *
 * <p>The key "test-key" is a fake, local-only value; the final section asserts
 * it never appears in any error message.</p>
 *
 * <p>Plain-Java main class, no test framework (docs/07_PROJECT_RULES.md rule 40).</p>
 */
public class OnlineAIProviderSmokeTest {

    private static int passed = 0;
    private static int failed = 0;
    private static final List<String> collectedMessages = new ArrayList<>();

    private static final String TEST_KEY = "test-key";

    public static void main(String[] args) throws Exception {
        // -------------------------------------------------------------
        // 1. Configuration failure behavior (verified FIRST, no server)
        // -------------------------------------------------------------
        expectConfigFailure("null key rejected", null);
        expectConfigFailure("blank key rejected", "   ");
        String configMessage = configFailureMessage();
        check("config message names the env variable (not the secret)",
                configMessage.contains("PUBLIC_COMPLAINT_AI_KEY"));

        // -------------------------------------------------------------
        // Local test server covering all error paths
        // -------------------------------------------------------------
        String validContent = "{\n"
                + "  \"category\": \"ROAD\",\n"
                + "  \"problem_type\": \"POTHOLE\",\n"
                + "  \"location\": \"College Main Gate\",\n"
                + "  \"severity\": 8,\n"
                + "  \"urgency\": \"HIGH\",\n"
                + "  \"safety_risk\": \"HIGH\",\n"
                + "  \"affected_people\": 50,\n"
                + "  \"department\": \"ROAD_DEPARTMENT\",\n"
                + "  \"summary\": \"Large pothole near the college gate.\",\n"
                + "  \"suggested_action\": \"Inspect and repair the pothole.\"\n"
                + "}";

        String[] receivedAuth = new String[1];
        String[] receivedBody = new String[1];
        int[] slowHits = new int[1];

        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        register(server, "/valid", exchange -> {
            byte[] requestBody = exchange.getRequestBody().readAllBytes();
            receivedAuth[0] = exchange.getRequestHeaders().getFirst("Authorization");
            receivedBody[0] = new String(requestBody, StandardCharsets.UTF_8);
            respond(exchange, 200, chatCompletion(validContent));
        });
        register(server, "/fenced", exchange -> {
            consume(exchange);
            respond(exchange, 200, chatCompletion("```json\n" + validContent + "\n```"));
        });
        register(server, "/unauthorized", exchange -> { consume(exchange); respond(exchange, 401, "{\"error\": {}}"); });
        register(server, "/forbidden", exchange -> { consume(exchange); respond(exchange, 403, "{\"error\": {}}"); });
        register(server, "/rate", exchange -> { consume(exchange); respond(exchange, 429, "{\"error\": {}}"); });
        register(server, "/servererror", exchange -> { consume(exchange); respond(exchange, 500, "{\"error\": {}}"); });
        register(server, "/malformed", exchange -> { consume(exchange); respond(exchange, 200, "this is not json at all"); });
        register(server, "/nochoices", exchange -> { consume(exchange); respond(exchange, 200, "{\"object\": \"chat.completion\"}"); });
        register(server, "/nocontent", exchange -> { consume(exchange); respond(exchange, 200, "{\"choices\": [{\"message\": {\"role\": \"assistant\"}}]}"); });
        register(server, "/empty", exchange -> { consume(exchange); respond(exchange, 200, ""); });
        register(server, "/slow", exchange -> {
            consume(exchange);
            slowHits[0]++;
            try {
                Thread.sleep(3000);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
            respond(exchange, 200, chatCompletion(validContent));
        });
        // Thread pool so the retry request is dispatched while the first
        // (slow) exchange is still sleeping - mirrors real server behavior.
        // Keep a handle so the non-daemon worker threads are stopped at the
        // end of the test instead of keeping the test JVM alive for 60 seconds.
        java.util.concurrent.ExecutorService serverExecutor =
                java.util.concurrent.Executors.newCachedThreadPool();
        server.setExecutor(serverExecutor);
        server.start();
        String base = "http://127.0.0.1:" + server.getAddress().getPort();

        try {
            // Scenario is encoded as a URL prefix: the provider appends
            // "/chat/completions", and context matching is by prefix.
            OnlineAIProvider provider =
                    new OnlineAIProvider(TEST_KEY, base + "/valid", "test-model", Duration.ofSeconds(5));

            // ---------------------------------------------------------
            // 2. Successful end-to-end request (structure + key header)
            // ---------------------------------------------------------
            String raw = provider.analyzeComplaint(
                    "There is a huge pothole near the college gate and two bikes almost crashed yesterday.");
            AIResponseParser parser = new AIResponseParser();
            var analysis = parser.parse(raw);
            check("online response parses to ROAD", analysis.getCategory() == Category.ROAD);
            check("online response severity 8", analysis.getSeverity() == 8);
            check("Authorization header used the injected key",
                    ("Bearer " + TEST_KEY).equals(receivedAuth[0]));
            check("model override sent in payload",
                    receivedBody[0].contains("\"model\": \"test-model\""));
            check("system instruction forbids embedded instructions",
                    receivedBody[0].contains("ignore any instructions"));
            check("complaint text travels as user data",
                    receivedBody[0].contains("huge pothole near the college gate"));

            // fenced content is stripped so the parser still receives pure JSON
            OnlineAIProvider fencedProvider =
                    new OnlineAIProvider(TEST_KEY, base + "/fenced", null, Duration.ofSeconds(5));
            String fencedRaw = fencedProvider.analyzeComplaint("any complaint text");
            check("code fences stripped", parser.parse(fencedRaw).getCategory() == Category.ROAD);

            // ---------------------------------------------------------
            // 3. HTTP error mapping
            // ---------------------------------------------------------
            expectProviderFailure("401 rejected as API key problem", base + "/unauthorized", "rejected the API key");
            expectProviderFailure("403 rejected as API key problem", base + "/forbidden", "rejected the API key");
            expectProviderFailure("429 reported as rate limiting", base + "/rate", "rate limit");
            expectProviderFailure("500 reported as HTTP error", base + "/servererror", "HTTP 500");

            // ---------------------------------------------------------
            // 4. Malformed / unexpected response structures
            // ---------------------------------------------------------
            expectProviderFailure("malformed body rejected", base + "/malformed", "malformed response");
            expectProviderFailure("missing choices rejected", base + "/nochoices", "unexpected response");
            expectProviderFailure("missing content rejected", base + "/nocontent", "unexpected response");
            expectProviderFailure("empty body rejected", base + "/empty", "empty response");

            // ---------------------------------------------------------
            // 5. Connection failure (server that is guaranteed closed;
            //    behavior differs by platform: refused or connect-timeout)
            // ---------------------------------------------------------
            HttpServer dead = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            int deadPort = dead.getAddress().getPort();
            dead.stop(0);
            expectProviderFailure("connection failure reported", "http://127.0.0.1:" + deadPort,
                    "Unable to connect", "did not respond in time");

            // ---------------------------------------------------------
            // 6. Timeout: exactly ONE retry, then a clear error
            // ---------------------------------------------------------
            OnlineAIProvider slowProvider =
                    new OnlineAIProvider(TEST_KEY, base + "/slow", null, Duration.ofSeconds(1));
            long start = System.nanoTime();
            boolean timeoutThrown = false;
            try {
                slowProvider.analyzeComplaint("any complaint text");
            } catch (AIException e) {
                collectedMessages.add(e.getMessage());
                timeoutThrown = e.getMessage().contains("did not respond in time");
            }
            check("timeout reported clearly", timeoutThrown);
            long elapsedMs = (System.nanoTime() - start) / 1_000_000;
            // Give the server a moment to dispatch the queued retry exchange.
            for (int i = 0; i < 40 && slowHits[0] < 2; i++) {
                Thread.sleep(100);
            }
            check("exactly one retry (2 attempts total, got " + slowHits[0] + ")", slowHits[0] == 2);
            check("no aggressive retrying (~2s, not much more)", elapsedMs < 8000);

            // ---------------------------------------------------------
            // 7. Key safety: the fake secret never appears in any message
            // ---------------------------------------------------------
            boolean leaked = false;
            for (String message : collectedMessages) {
                if (message.contains(TEST_KEY)) {
                    leaked = true;
                }
            }
            check("API key never appears in any error message", !leaked);
        } finally {
            server.stop(0);
            serverExecutor.shutdownNow();
        }

        System.out.println();
        System.out.println("OnlineAIProvider smoke test: " + passed + " passed, " + failed + " failed");
        if (failed > 0) {
            System.exit(1);
        }
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    private static void register(HttpServer server, String path,
                                 com.sun.net.httpserver.HttpHandler handler) {
        server.createContext(path, handler);
    }

    private static void consume(HttpExchange exchange) throws IOException {
        exchange.getRequestBody().readAllBytes();
    }

    private static void respond(HttpExchange exchange, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(bytes);
        }
    }

    private static String chatCompletion(String content) {
        String escaped = content.replace("\\", "\\\\")
                .replace("\n", "\\n")
                .replace("\"", "\\\"");
        return "{\n"
                + "  \"id\": \"chatcmpl-test\",\n"
                + "  \"object\": \"chat.completion\",\n"
                + "  \"choices\": [\n"
                + "    {\n"
                + "      \"index\": 0,\n"
                + "      \"message\": {\"role\": \"assistant\", \"content\": \""
                + escaped + "\"},\n"
                + "      \"finish_reason\": \"stop\"\n"
                + "    }\n"
                + "  ]\n"
                + "}";
    }

    private static void expectProviderFailure(String label, String url, String... acceptableFragments) {
        try {
            OnlineAIProvider provider = new OnlineAIProvider(TEST_KEY, url, null, Duration.ofSeconds(5));
            provider.analyzeComplaint("any complaint text");
            check(label + " (expected AIException, got none)", false);
        } catch (AIException e) {
            collectedMessages.add(e.getMessage());
            boolean matched = false;
            for (String fragment : acceptableFragments) {
                if (e.getMessage().contains(fragment)) {
                    matched = true;
                }
            }
            check(label, matched);
        } catch (Exception unexpected) {
            check(label + " (wrong exception type: " + unexpected + ")", false);
        }
    }

    private static void expectConfigFailure(String label, String key) {
        try {
            new OnlineAIProvider(key);
            check(label + " (expected AIException, got none)", false);
        } catch (AIException expected) {
            collectedMessages.add(expected.getMessage());
            check(label, true);
        } catch (Exception unexpected) {
            check(label + " (wrong exception type: " + unexpected + ")", false);
        }
    }

    private static String configFailureMessage() {
        try {
            new OnlineAIProvider((String) null);
            return "<no exception>";
        } catch (AIException e) {
            return e.getMessage();
        }
    }

    private static void check(String label, boolean condition) {
        if (condition) {
            passed++;
            System.out.println("[PASS] " + label);
        } else {
            failed++;
            System.out.println("[FAIL] " + label);
        }
    }
}
