package com.example.java17webapp;

import com.example.java17webapp.json.JsonCodec;
import com.example.java17webapp.server.TaskBoardServer;
import com.example.java17webapp.store.BoardStore;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Pure Java 25 integration and unit test suite with zero external test dependencies.
 */
public final class WebAppTest {

    private static final HttpClient CLIENT = HttpClient.newHttpClient();

    public static void main(String[] args) throws Exception {
        run("JSON escapes decode and values survive round trip", WebAppTest::testJsonCodecRoundTripAndEscapes);
        run("Malformed JSON inputs are rejected", WebAppTest::testJsonCodecRejectsMalformedInput);
        run("Home and index serve HTML, reject POST, and health reports runtime", WebAppTest::testHomePageAndHealthEndpoint);
        run("Tasks and notes can be created, updated, filtered, cleared and deleted", WebAppTest::testTaskAndNoteLifecycle);
        run("Invalid input, wrong methods and missing items return error statuses", WebAppTest::testValidationAndErrorHandling);
        run("Store accepts limits and rejects invalid fields without mutation", FocusedUnitTests::storeAcceptsLimitsAndRejectsInvalidFieldsWithoutMutation);
        run("Store mutations persist and invalid updates leave item unchanged", FocusedUnitTests::storeMutationsPersistAndInvalidUpdatesLeaveItemUnchanged);
        run("Enums normalize and JSON rejects malformed input", FocusedUnitTests::enumsNormalizeAndJsonRejectsMalformedInput);
        run("Invalid field types return 400 without changing board", FocusedApiTests::invalidFieldTypesReturn400WithoutChangingBoard);
        run("Invalid requests and routes return errors without creating items", FocusedApiTests::invalidRequestsAndRoutesReturnErrorsWithoutCreatingItems);
        run("Filters and mutations reflect persisted state", FocusedApiTests::filtersAndMutationsReflectPersistedState);
        run("Content is preserved and oversized bodies are rejected (includes static source checks)", FocusedApiTests::contentIsPreservedAndOversizedBodiesAreRejected);
        System.out.println("All 12 pure Java 25 test suites passed.");
    }

    @FunctionalInterface
    private interface CheckedTest { void run() throws Exception; }

    private static void run(String name, CheckedTest test) throws Exception {
        test.run();
        System.out.println("PASS: " + name);
    }

    private static void testJsonCodecRoundTripAndEscapes() {
        String raw = "{\"title\":\"Line1\\nLine2\\t\\\"quoted\\\" \\u0041\\\\\",\"count\":42,\"ok\":true,\"none\":null,\"list\":[1,2.5]}";
        Map<String, Object> parsed = JsonCodec.parseObject(raw);
        assertEquals("Line1\nLine2\t\"quoted\" A\\", parsed.get("title"), "Decoded escaped string");
        assertEquals(42, parsed.get("count"), "Decoded integer");
        assertEquals(Boolean.TRUE, parsed.get("ok"), "Decoded boolean");
        assertTrue(parsed.containsKey("none") && parsed.get("none") == null, "Decoded null");
        assertEquals(List.of(1, 2.5), parsed.get("list"), "Decoded array");

        String encoded = JsonCodec.stringify(parsed);
        Map<String, Object> reparsed = JsonCodec.parseObject(encoded);
        assertEquals(parsed.get("title"), reparsed.get("title"), "Round-trip string");
        assertEquals(42, reparsed.get("count"), "Round-trip integer");
    }

    private static void testJsonCodecRejectsMalformedInput() {
        assertThrowsIllegalArg(() -> JsonCodec.parseObject(""), "Empty JSON");
        assertThrowsIllegalArg(() -> JsonCodec.parseObject("[1, 2]"), "Array instead of object");
        assertThrowsIllegalArg(() -> JsonCodec.parseObject("{\"a\":}"), "Missing value");
        assertThrowsIllegalArg(() -> JsonCodec.parseObject("{\"a\":1} trailing"), "Trailing content");
    }

    private static void testHomePageAndHealthEndpoint() throws Exception {
        TaskBoardServer server = new TaskBoardServer(0, new BoardStore(true));
        server.start();
        try {
            String base = "http://127.0.0.1:" + server.port();

            HttpResponse<String> home = send("GET", base + "/", null);
            assertEquals(200, home.statusCode(), "Home status");
            assertTrue(home.headers().firstValue("Content-Type").orElse("").contains("text/html"),
                    "Home Content-Type");
            assertTrue(home.body().contains("Task &amp; Notes Board"), "Home title");

            HttpResponse<String> index = send("GET", base + "/index.html", null);
            assertEquals(200, index.statusCode(), "Index status");
            assertTrue(index.headers().firstValue("Content-Type").orElse("").contains("text/html"), "Index Content-Type");
            assertEquals(home.body(), index.body(), "Index serves the same page as root");
            for (String path : List.of("/", "/index.html")) {
                HttpResponse<String> wrongMethod = send("POST", base + path, null);
                assertEquals(405, wrongMethod.statusCode(), "POST " + path + " returns 405");
                assertEquals("GET", wrongMethod.headers().firstValue("Allow").orElse(""), "POST " + path + " Allow header");
                assertEquals("Method not allowed", JsonCodec.parseObject(wrongMethod.body()).get("error"),
                        "POST " + path + " error body");
            }

            HttpResponse<String> health = send("GET", base + "/api/health", null);
            assertEquals(200, health.statusCode(), "Health status");
            Map<String, Object> healthJson = JsonCodec.parseObject(health.body());
            assertEquals("ok", healthJson.get("status"), "Health ok");
            assertEquals("25", healthJson.get("compiledFor"), "Compiled for 25");
            assertEquals(Runtime.version().toString(), healthJson.get("javaVersion"), "Runtime version");
        } finally {
            server.stop(0);
        }
    }

    @SuppressWarnings("unchecked")
    private static void testTaskAndNoteLifecycle() throws Exception {
        TaskBoardServer server = new TaskBoardServer(0, new BoardStore(false));
        server.start();
        try {
            String base = "http://127.0.0.1:" + server.port();

            // Create a task
            HttpResponse<String> createTask = send("POST", base + "/api/items",
                    JsonCodec.stringify(Map.of(
                            "kind", "TASK",
                            "title", "Write pure Java 17 server",
                            "body", "Use com.sun.net.httpserver.HttpServer",
                            "priority", "HIGH",
                            "tag", "#backend"
                    )));
            assertEquals(201, createTask.statusCode(), "Create task status");
            Map<String, Object> createdTaskResp = JsonCodec.parseObject(createTask.body());
            Map<String, Object> task = (Map<String, Object>) createdTaskResp.get("item");
            long taskId = ((Number) task.get("id")).longValue();
            assertEquals("backend", task.get("tag"), "Tag strips leading #");
            assertEquals(Boolean.FALSE, task.get("completed"), "Task starts open");

            // Create a note
            HttpResponse<String> createNote = send("POST", base + "/api/items",
                    JsonCodec.stringify(Map.of(
                            "kind", "NOTE",
                            "title", "Architecture note",
                            "body", "Zero runtime dependencies",
                            "priority", "LOW",
                            "tag", "docs"
                    )));
            assertEquals(201, createNote.statusCode(), "Create note status");

            // Toggle task completion
            HttpResponse<String> toggle = send("POST", base + "/api/items/" + taskId + "/toggle", "{}");
            assertEquals(200, toggle.statusCode(), "Toggle status");
            Map<String, Object> toggledItem = (Map<String, Object>) JsonCodec.parseObject(toggle.body()).get("item");
            assertEquals(Boolean.TRUE, toggledItem.get("completed"), "Task toggled to completed");

            // Patch task title and priority
            HttpResponse<String> patch = send("PATCH", base + "/api/items/" + taskId,
                    JsonCodec.stringify(Map.of(
                            "title", "Ship pure Java 17 server",
                            "priority", "MEDIUM"
                    )));
            assertEquals(200, patch.statusCode(), "Patch status");
            Map<String, Object> patchedItem = (Map<String, Object>) JsonCodec.parseObject(patch.body()).get("item");
            assertEquals("Ship pure Java 17 server", patchedItem.get("title"), "Patched title");
            assertEquals("MEDIUM", patchedItem.get("priority"), "Patched priority");

            // Filter by search query and status
            HttpResponse<String> filtered = send("GET", base + "/api/items?kind=TASK&status=done&q=Ship", null);
            assertEquals(200, filtered.statusCode(), "Filtered status");
            Map<String, Object> filteredBody = JsonCodec.parseObject(filtered.body());
            List<Object> items = (List<Object>) filteredBody.get("items");
            assertEquals(1, items.size(), "Filtered count");
            Map<String, Object> stats = (Map<String, Object>) filteredBody.get("stats");
            assertEquals(2, stats.get("total"), "Total items");
            assertEquals(1, stats.get("completedTasks"), "Completed tasks");
            assertEquals(1, stats.get("notes"), "Notes count");

            // Clear completed tasks
            HttpResponse<String> cleared = send("DELETE", base + "/api/items/completed", null);
            assertEquals(200, cleared.statusCode(), "Clear completed status");
            assertEquals(1, JsonCodec.parseObject(cleared.body()).get("removed"), "Removed count");

            // Remaining note is still listed and can be deleted
            HttpResponse<String> remaining = send("GET", base + "/api/items", null);
            assertEquals(200, remaining.statusCode(), "Remaining items status");
            List<Object> remainingItems = (List<Object>) JsonCodec.parseObject(remaining.body()).get("items");
            assertEquals(1, remainingItems.size(), "One note remains");
            long noteId = ((Number) ((Map<String, Object>) remainingItems.get(0)).get("id")).longValue();

            HttpResponse<String> deleted = send("DELETE", base + "/api/items/" + noteId, null);
            assertEquals(200, deleted.statusCode(), "Delete note status");
            HttpResponse<String> afterDelete = send("GET", base + "/api/items", null);
            assertEquals(200, afterDelete.statusCode(), "List after delete status");
            assertEquals(0, ((List<?>) JsonCodec.parseObject(afterDelete.body()).get("items")).size(), "No items after delete");
        } finally {
            server.stop(0);
        }
    }

    private static void testValidationAndErrorHandling() throws Exception {
        TaskBoardServer server = new TaskBoardServer(0, new BoardStore(false));
        server.start();
        try {
            String base = "http://127.0.0.1:" + server.port();

            HttpResponse<String> blankTitle = send("POST", base + "/api/items",
                    "{\"kind\":\"TASK\",\"title\":\"   \"}");
            assertEquals(400, blankTitle.statusCode(), "Blank title returns 400");

            HttpResponse<String> badMethod = send("PUT", base + "/api/health", "{}");
            assertEquals(405, badMethod.statusCode(), "Wrong method returns 405");

            HttpResponse<String> missingItem = send("DELETE", base + "/api/items/999", null);
            assertEquals(404, missingItem.statusCode(), "Missing id returns 404");

            HttpResponse<String> invalidId = send("DELETE", base + "/api/items/abc", null);
            assertEquals(400, invalidId.statusCode(), "Non-numeric id returns 400");
        } finally {
            server.stop(0);
        }
    }

    private static HttpResponse<String> send(String method, String url, String body) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(url));
        if (body == null) {
            builder.method(method, HttpRequest.BodyPublishers.noBody());
        } else {
            builder.header("Content-Type", "application/json");
            builder.method(method, HttpRequest.BodyPublishers.ofString(body));
        }
        return CLIENT.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }

    private static void assertEquals(Object expected, Object actual, String message) {
        if (!Objects.equals(expected, actual)) {
            throw new AssertionError(message + " - expected <" + expected + "> but got <" + actual + ">");
        }
    }

    private static void assertTrue(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }

    private static void assertThrowsIllegalArg(Runnable runnable, String message) {
        try {
            runnable.run();
        } catch (IllegalArgumentException expected) {
            return;
        }
        throw new AssertionError("Expected IllegalArgumentException for: " + message);
    }
}
