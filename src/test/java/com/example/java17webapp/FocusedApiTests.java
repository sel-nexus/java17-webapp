package com.example.java17webapp;

import com.example.java17webapp.json.JsonCodec;
import com.example.java17webapp.server.TaskBoardServer;
import com.example.java17webapp.store.BoardStore;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Objects;

final class FocusedApiTests {
    private static final HttpClient CLIENT = HttpClient.newHttpClient();
    private FocusedApiTests() { }

    static void invalidFieldTypesReturn400WithoutChangingBoard() throws Exception {
        TaskBoardServer server = new TaskBoardServer(0, new BoardStore(false));
        server.start();
        try {
            String base = "http://127.0.0.1:" + server.port();
            HttpResponse<String> created = send("POST", base + "/api/items",
                    "{\"title\":\"Original\",\"kind\":\"TASK\",\"priority\":\"HIGH\",\"tag\":\"work\"}");
            equal(201, created.statusCode(), "seed create status");
            long id = ((Number) item(created).get("id")).longValue();
            Map<?, ?> expectedItem = item(created);
            Map<String, Object> before = boardSnapshot(base, expectedItem);
            HttpResponse<String> itemGet = send("GET", base + "/api/items/" + id, null);
            error(itemGet, 405);
            equal("PATCH, PUT, DELETE", itemGet.headers().firstValue("Allow").orElse(""), "item GET Allow header");
            for (String field : List.of("kind", "priority", "tag")) {
                for (Object invalid : List.of(42, false, List.of("x"), Map.of("x", "y"))) {
                    String createBody = JsonCodec.stringify(Map.of("title", "New", field, invalid));
                    error(send("POST", base + "/api/items", createBody), 400);
                    equal(before, boardSnapshot(base, expectedItem),
                            "rejected create leaves board unchanged: " + field + "=" + invalid);
                    String updateBody = JsonCodec.stringify(Map.of("title", "Changed", field, invalid));
                    for (String method : List.of("PATCH", "PUT")) {
                        error(send(method, base + "/api/items/" + id, updateBody), 400);
                        equal(before, boardSnapshot(base, expectedItem),
                                "rejected " + method + " leaves board unchanged: " + field + "=" + invalid);
                    }
                }
            }
            for (String field : List.of("title", "body")) {
                for (Object invalid : List.of(42, false, List.of("x"), Map.of("x", "y"))) {
                    String updateBody = field.equals("title")
                            ? JsonCodec.stringify(Map.of("title", invalid, "body", "Changed"))
                            : JsonCodec.stringify(Map.of("title", "Changed", "body", invalid));
                    for (String method : List.of("PATCH", "PUT")) {
                        error(send(method, base + "/api/items/" + id, updateBody), 400);
                        equal(before, boardSnapshot(base, expectedItem),
                                "rejected " + method + " leaves board unchanged: " + field + "=" + invalid);
                    }
                }
            }
        } finally { server.stop(0); }
    }

    static void invalidRequestsAndRoutesReturnErrorsWithoutCreatingItems() throws Exception {
        TaskBoardServer server = new TaskBoardServer(0, new BoardStore(false));
        server.start();
        try {
            String base = "http://127.0.0.1:" + server.port();
            for (String body : List.of("{}", "{\"title\":null}", "{\"title\":42}", "{\"title\":\" \"}",
                    "{\"title\":\"ok\",\"kind\":\"OTHER\"}", "{\"title\":\"ok\",\"priority\":\"URGENT\"}",
                    "{\"title\":\"ok\",\"body\":false}", "[1]", "{bad")) {
                error(send("POST", base + "/api/items", body), 400);
            }
            for (String field : List.of("title", "body", "tag")) {
                int max = switch (field) { case "title" -> 120; case "body" -> 1000; default -> 32; };
                String body = JsonCodec.stringify(Map.of("title", field.equals("title") ? "x".repeat(max + 1) : "ok",
                        field.equals("title") ? "body" : field, field.equals("title") ? "" : "x".repeat(max + 1)));
                error(send("POST", base + "/api/items", body), 400);
            }
            error(send("GET", base + "/api/items?kind=bad", null), 400);
            error(send("GET", base + "/api/items?status=bad", null), 400);
            for (String id : List.of("0", "-1", "abc", "9223372036854775808", "1/extra")) {
                error(send("DELETE", base + "/api/items/" + id, null), 400);
            }
            error(send("POST", base + "/api/items/999/toggle", "{}"), 404);
            error(send("PATCH", base + "/api/items/999", "{}"), 404);
            error(send("DELETE", base + "/api/items/999", null), 404);
            HttpResponse<String> wrongMethod = send("GET", base + "/api/items/completed", null);
            error(wrongMethod, 405);
            equal("DELETE", wrongMethod.headers().firstValue("Allow").orElse(""), "Allow header");
            error(send("GET", base + "/api/items/1/toggle", null), 405);
            error(send("DELETE", base + "/api/items", null), 405);
            error(send("GET", base + "/%2e%2e/etc/passwd", null), 404);
            HttpResponse<String> list = send("GET", base + "/api/items", null);
            equal(200, list.statusCode(), "list after rejected creates");
            equal(0, items(list).size(), "rejections leave board empty");
        } finally { server.stop(0); }
    }

    static void filtersAndMutationsReflectPersistedState() throws Exception {
        TaskBoardServer server = new TaskBoardServer(0, new BoardStore(false));
        server.start();
        try {
            String base = "http://127.0.0.1:" + server.port();
            HttpResponse<String> created = send("POST", base + "/api/items", "{\"title\":\"Alpha + Beta\",\"tag\":\"Work\",\"priority\":\"low\"}");
            equal(201, created.statusCode(), "create status");
            long id = ((Number) item(created).get("id")).longValue();
            HttpResponse<String> note = send("POST", base + "/api/items", "{\"kind\":\"NOTE\",\"title\":\"Other\"}");
            equal(201, note.statusCode(), "note create status");
            equal(1, count(base, "?kind=task&status=open&q=Alpha+%2B+Beta&tag=work"), "decoded filters");
            equal(2, count(base, "?kind=ALL&status=all"), "all filters");
            equal(1, count(base, "?status=open&status=done&status=open&kind=TASK"), "last duplicate query wins");
            equal(200, send("POST", base + "/api/items/" + id + "/toggle", "{}").statusCode(), "toggle status");
            equal(1, count(base, "?status=completed"), "toggle persisted in completed filter");
            equal(1, count(base, "?status=done"), "done alias");
            HttpResponse<String> badPatch = send("PATCH", base + "/api/items/" + id, "{\"completed\":\"true\"}");
            error(badPatch, 400);
            error(send("PATCH", base + "/api/items/" + id, "{\"title\":null}"), 400);
            equal(1, count(base, "?status=done&q=Alpha"), "invalid patches leave state unchanged");
            equal(200, send("PUT", base + "/api/items/" + id, "{\"title\":\"Revised\",\"priority\":\"high\"}").statusCode(), "PUT update");
            HttpResponse<String> revised = send("GET", base + "/api/items?status=done&q=Revised", null);
            equal(200, revised.statusCode(), "re-read status");
            equal("HIGH", ((Map<?, ?>) items(revised).get(0)).get("priority"), "priority persisted");
            HttpResponse<String> clear = send("DELETE", base + "/api/items/completed", null);
            equal(200, clear.statusCode(), "clear status");
            equal(1, json(clear).get("removed"), "clear count");
            equal(0, count(base, "?status=done"), "clear persisted");
            equal(1, count(base, "?kind=NOTE"), "note remains after clear");
            long noteId = ((Number) item(note).get("id")).longValue();
            equal(200, send("DELETE", base + "/api/items/" + noteId, null).statusCode(), "delete status");
            equal(0, count(base, ""), "delete persisted");
            error(send("DELETE", base + "/api/items/" + noteId, null), 404);
        } finally { server.stop(0); }
    }

    static void contentIsPreservedAndOversizedBodiesAreRejected() throws Exception {
        TaskBoardServer server = new TaskBoardServer(0, new BoardStore(false));
        server.start();
        try {
            String base = "http://127.0.0.1:" + server.port();
            String payload = "<script>alert(\"x\")</script> & '";
            HttpResponse<String> created = send("POST", base + "/api/items", JsonCodec.stringify(Map.of("title", payload, "body", payload, "tag", payload)));
            equal(201, created.statusCode(), "literal content accepted");
            equal(payload, item(created).get("title"), "JSON preserves title as data");
            HttpResponse<String> found = send("GET", base + "/api/items?q=" + URLEncoder.encode(payload, StandardCharsets.UTF_8), null);
            equal(200, found.statusCode(), "encoded query status");
            equal(payload, ((Map<?, ?>) items(found).get(0)).get("body"), "JSON preserves body on reread");
            equal(true, found.headers().firstValue("Content-Type").orElse("").startsWith("application/json"), "JSON response type");
            HttpResponse<String> home = send("GET", base + "/", null);
            equal(200, home.statusCode(), "home status");
            // Static source checks only; they do not execute or verify browser rendering.
            equal(true, home.body().contains("title.textContent = item.title"), "static source: title uses textContent");
            equal(true, home.body().contains("body.textContent = item.body"), "static source: body uses textContent");
            equal(true, home.body().contains("tagBtn.textContent = \"#\" + item.tag"), "static source: tag uses textContent");
            String atLimit = "{\"title\":\"size\"}" + " ".repeat(65536 - "{\"title\":\"size\"}".length());
            HttpResponse<String> atLimitCreated = send("POST", base + "/api/items", atLimit);
            equal(201, atLimitCreated.statusCode(), "64 KiB accepted");
            equal("size", item(atLimitCreated).get("title"), "64 KiB item title");
            List<Map<?, ?>> expectedItems = List.of(item(created), item(atLimitCreated));
            equal(false, Objects.equals(item(created).get("id"), item(atLimitCreated).get("id")), "created item identities differ");
            Map<String, Object> beforeOversized = oversizedBoardSnapshot(base, expectedItems);
            HttpResponse<String> oversized = send("POST", base + "/api/items", atLimit + " ");
            error(oversized, 400);
            equal("Request body exceeds 64 KB limit", json(oversized).get("error"), "ASCII size error");
            equal(beforeOversized, oversizedBoardSnapshot(base, expectedItems), "oversized ASCII request leaves board unchanged");
            String unicodeJson = "{\"title\":\"sizé\"}";
            String unicodeBody = unicodeJson + " ".repeat(65536 - unicodeJson.length());
            equal(65536, unicodeBody.length(), "multibyte payload character count");
            equal(65537, unicodeBody.getBytes(StandardCharsets.UTF_8).length, "multibyte payload byte count");
            equal("sizé", JsonCodec.parseObject(unicodeBody).get("title"), "multibyte payload is valid JSON");
            HttpResponse<String> unicodeOversized = send("POST", base + "/api/items", unicodeBody);
            error(unicodeOversized, 400);
            equal("Request body exceeds 64 KB limit", json(unicodeOversized).get("error"), "multibyte size error");
            equal(beforeOversized, oversizedBoardSnapshot(base, expectedItems), "oversized multibyte request leaves board unchanged");
        } finally { server.stop(0); }
    }

    private static int count(String base, String query) throws Exception {
        HttpResponse<String> response = send("GET", base + "/api/items" + query, null);
        equal(200, response.statusCode(), "list status " + query);
        return items(response).size();
    }

    private static Map<String, Object> boardSnapshot(String base, Map<?, ?> expectedItem) throws Exception {
        HttpResponse<String> response = send("GET", base + "/api/items", null);
        equal(200, response.statusCode(), "board snapshot status");
        equal(List.of(expectedItem), items(response), "board snapshot contains original item");
        return json(response);
    }

    private static Map<String, Object> oversizedBoardSnapshot(String base, List<Map<?, ?>> expectedItems) throws Exception {
        HttpResponse<String> response = send("GET", base + "/api/items", null);
        equal(200, response.statusCode(), "oversized test board snapshot status");
        List<?> actualItems = items(response);
        equal(expectedItems.size(), actualItems.size(), "oversized test board item count");
        equal(true, actualItems.containsAll(expectedItems), "oversized test board contains both created items");
        return json(response);
    }

    private static HttpResponse<String> send(String method, String url, String body) throws Exception {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(url));
        request.method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body));
        return CLIENT.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    private static Map<String, Object> json(HttpResponse<String> response) { return JsonCodec.parseObject(response.body()); }
    private static Map<?, ?> item(HttpResponse<String> response) { return (Map<?, ?>) json(response).get("item"); }
    private static List<?> items(HttpResponse<String> response) { return (List<?>) json(response).get("items"); }
    private static void error(HttpResponse<String> response, int status) {
        equal(status, response.statusCode(), "error status");
        equal(true, json(response).get("error") instanceof String, "error body");
    }
    private static void equal(Object expected, Object actual, String name) {
        if (!Objects.equals(expected, actual)) throw new AssertionError(name + ": expected " + expected + ", got " + actual);
    }
}
