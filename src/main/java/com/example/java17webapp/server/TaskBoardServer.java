package com.example.java17webapp.server;

import com.example.java17webapp.json.JsonCodec;
import com.example.java17webapp.model.BoardItem;
import com.example.java17webapp.model.BoardItem.ItemKind;
import com.example.java17webapp.model.BoardItem.Priority;
import com.example.java17webapp.store.BoardStore;
import com.example.java17webapp.store.BoardStore.Patch;
import com.sun.net.httpserver.Headers;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Pure JDK 25 HTTP server exposing the interactive Task &amp; Notes Board UI and JSON REST API.
 */
public final class TaskBoardServer {

    private static final int MAX_BODY_BYTES = 64 * 1024;
    private static final String STATIC_RESOURCE = "/static/index.html";
    private static final Path STATIC_FALLBACK = Path.of("src", "main", "resources", "static", "index.html");

    private final HttpServer server;
    private final ExecutorService executor;
    private final BoardStore store;
    private final byte[] indexHtmlBytes;

    public TaskBoardServer(int port) throws IOException {
        this(port, new BoardStore());
    }

    public TaskBoardServer(int port, BoardStore store) throws IOException {
        this.store = store;
        this.indexHtmlBytes = loadIndexHtml();
        this.server = HttpServer.create(new InetSocketAddress("127.0.0.1", port), 0);
        AtomicInteger threadNumber = new AtomicInteger(1);
        this.executor = Executors.newFixedThreadPool(
                Math.max(4, Runtime.getRuntime().availableProcessors()),
                runnable -> {
                    Thread thread = new Thread(runnable, "http-worker-" + threadNumber.getAndIncrement());
                    thread.setDaemon(true);
                    return thread;
                });
        this.server.setExecutor(executor);
        registerRoutes();
    }

    public void start() {
        server.start();
    }

    public void stop(int delaySeconds) {
        server.stop(delaySeconds);
        executor.shutdownNow();
    }

    public int port() {
        return server.getAddress().getPort();
    }

    private void registerRoutes() {
        server.createContext("/", this::handleRoot);
        server.createContext("/api/health", this::handleHealth);
        server.createContext("/api/items", this::handleItems);
    }

    private void handleRoot(HttpExchange exchange) throws IOException {
        try (exchange) {
            String path = exchange.getRequestURI().getPath();
            if (!"/".equals(path) && !"/index.html".equals(path)) {
                sendJson(exchange, 404, Map.of("error", "Not found"));
                return;
            }
            if (!"GET".equalsIgnoreCase(exchange.getRequestMethod())) {
                sendMethodNotAllowed(exchange, "GET");
                return;
            }
            Headers headers = exchange.getResponseHeaders();
            headers.set("Content-Type", "text/html; charset=utf-8");
            headers.set("Cache-Control", "no-store");
            sendBytes(exchange, 200, indexHtmlBytes);
        }
    }

    private void handleHealth(HttpExchange exchange) throws IOException {
        try (exchange) {
            if (!"GET".equalsIgnoreCase(exchange.getRequestMethod())) {
                sendMethodNotAllowed(exchange, "GET");
                return;
            }
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("status", "ok");
            payload.put("javaVersion", Runtime.version().toString());
            payload.put("compiledFor", "25");
            sendJson(exchange, 200, payload);
        }
    }

    private void handleItems(HttpExchange exchange) throws IOException {
        try (exchange) {
            String method = exchange.getRequestMethod().toUpperCase(Locale.ROOT);
            String path = exchange.getRequestURI().getPath();

            try {
                if ("/api/items".equals(path) || "/api/items/".equals(path)) {
                    switch (method) {
                        case "GET" -> handleListItems(exchange);
                        case "POST" -> handleCreateItem(exchange);
                        default -> sendMethodNotAllowed(exchange, "GET, POST");
                    }
                    return;
                }

                if ("/api/items/completed".equals(path)) {
                    if ("DELETE".equals(method)) {
                        handleClearCompleted(exchange);
                    } else {
                        sendMethodNotAllowed(exchange, "DELETE");
                    }
                    return;
                }

                String remainder = path.substring("/api/items/".length());
                if (remainder.endsWith("/toggle")) {
                    if (!"POST".equals(method)) {
                        sendMethodNotAllowed(exchange, "POST");
                        return;
                    }
                    long id = parseId(remainder.substring(0, remainder.length() - "/toggle".length()));
                    handleToggleItem(exchange, id);
                    return;
                }

                long id = parseId(remainder);
                switch (method) {
                    case "PATCH", "PUT" -> handleUpdateItem(exchange, id);
                    case "DELETE" -> handleDeleteItem(exchange, id);
                    default -> sendMethodNotAllowed(exchange, "PATCH, PUT, DELETE");
                }
            } catch (IllegalArgumentException ex) {
                sendJson(exchange, 400, Map.of("error", ex.getMessage()));
            } catch (Exception ex) {
                sendJson(exchange, 500, Map.of("error", "Internal server error"));
            }
        }
    }

    private void handleListItems(HttpExchange exchange) throws IOException {
        Map<String, String> params = parseQuery(exchange.getRequestURI().getRawQuery());

        Optional<ItemKind> kindFilter = Optional.ofNullable(params.get("kind"))
                .filter(s -> !s.isBlank() && !"ALL".equalsIgnoreCase(s))
                .map(ItemKind::fromString);

        Optional<Boolean> completedFilter = parseStatusFilter(params.get("status"));
        Optional<String> queryFilter = Optional.ofNullable(params.get("q"));
        Optional<String> tagFilter = Optional.ofNullable(params.get("tag"));

        List<BoardItem> items = store.list(kindFilter, completedFilter, queryFilter, tagFilter);

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("items", items);
        payload.put("tags", store.tags());
        payload.put("stats", store.stats());
        sendJson(exchange, 200, payload);
    }

    private void handleCreateItem(HttpExchange exchange) throws IOException {
        Map<String, Object> body = JsonCodec.parseObject(readRequestBody(exchange));

        ItemKind kind = ItemKind.fromString(asString(body.get("kind")));
        String title = asString(body.get("title"));
        String details = asString(body.get("body"));
        Priority priority = Priority.fromString(asString(body.get("priority")));
        String tag = asString(body.get("tag"));

        BoardItem created = store.create(kind, title, details, priority, tag);
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("item", created);
        payload.put("tags", store.tags());
        payload.put("stats", store.stats());
        sendJson(exchange, 201, payload);
    }

    private void handleToggleItem(HttpExchange exchange, long id) throws IOException {
        Optional<BoardItem> updated = store.toggle(id);
        if (updated.isEmpty()) {
            sendJson(exchange, 404, Map.of("error", "Item not found: " + id));
            return;
        }
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("item", updated.get());
        payload.put("tags", store.tags());
        payload.put("stats", store.stats());
        sendJson(exchange, 200, payload);
    }

    private void handleUpdateItem(HttpExchange exchange, long id) throws IOException {
        Map<String, Object> body = JsonCodec.parseObject(readRequestBody(exchange));

        Optional<ItemKind> kind = body.containsKey("kind")
                ? Optional.of(ItemKind.fromString(asString(body.get("kind"))))
                : Optional.empty();
        Optional<String> title = body.containsKey("title")
                ? Optional.ofNullable(asString(body.get("title")))
                : Optional.empty();
        if (body.containsKey("title") && title.isEmpty()) {
            throw new IllegalArgumentException("Title must not be null");
        }
        Optional<String> details = body.containsKey("body")
                ? Optional.of(asStringOrEmpty(body.get("body")))
                : Optional.empty();
        Optional<Priority> priority = body.containsKey("priority")
                ? Optional.of(Priority.fromString(asString(body.get("priority"))))
                : Optional.empty();
        Optional<Boolean> completed = body.containsKey("completed")
                ? Optional.of(asBoolean(body.get("completed")))
                : Optional.empty();
        Optional<String> tag = body.containsKey("tag")
                ? Optional.of(asStringOrEmpty(body.get("tag")))
                : Optional.empty();

        Optional<BoardItem> updated = store.update(id, new Patch(kind, title, details, priority, completed, tag));
        if (updated.isEmpty()) {
            sendJson(exchange, 404, Map.of("error", "Item not found: " + id));
            return;
        }
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("item", updated.get());
        payload.put("tags", store.tags());
        payload.put("stats", store.stats());
        sendJson(exchange, 200, payload);
    }

    private void handleDeleteItem(HttpExchange exchange, long id) throws IOException {
        if (!store.delete(id)) {
            sendJson(exchange, 404, Map.of("error", "Item not found: " + id));
            return;
        }
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("deleted", true);
        payload.put("id", id);
        payload.put("tags", store.tags());
        payload.put("stats", store.stats());
        sendJson(exchange, 200, payload);
    }

    private void handleClearCompleted(HttpExchange exchange) throws IOException {
        int removed = store.clearCompleted();
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("removed", removed);
        payload.put("tags", store.tags());
        payload.put("stats", store.stats());
        sendJson(exchange, 200, payload);
    }

    private static Optional<Boolean> parseStatusFilter(String status) {
        if (status == null || status.isBlank() || "all".equalsIgnoreCase(status)) {
            return Optional.empty();
        }
        return switch (status.trim().toLowerCase(Locale.ROOT)) {
            case "open" -> Optional.of(Boolean.FALSE);
            case "done", "completed" -> Optional.of(Boolean.TRUE);
            default -> throw new IllegalArgumentException("Invalid status filter: " + status);
        };
    }

    private static long parseId(String raw) {
        if (raw == null || raw.isBlank() || raw.contains("/")) {
            throw new IllegalArgumentException("Invalid item id");
        }
        try {
            long id = Long.parseLong(raw);
            if (id <= 0) {
                throw new IllegalArgumentException("Invalid item id: " + raw);
            }
            return id;
        } catch (NumberFormatException ex) {
            throw new IllegalArgumentException("Invalid item id: " + raw);
        }
    }

    private static Map<String, String> parseQuery(String rawQuery) {
        Map<String, String> params = new LinkedHashMap<>();
        if (rawQuery == null || rawQuery.isBlank()) {
            return params;
        }
        for (String pair : rawQuery.split("&")) {
            if (pair.isEmpty()) {
                continue;
            }
            int eq = pair.indexOf('=');
            String key = eq >= 0 ? pair.substring(0, eq) : pair;
            String val = eq >= 0 ? pair.substring(eq + 1) : "";
            params.put(
                    URLDecoder.decode(key, StandardCharsets.UTF_8),
                    URLDecoder.decode(val, StandardCharsets.UTF_8)
            );
        }
        return params;
    }

    private static String readRequestBody(HttpExchange exchange) throws IOException {
        try (InputStream in = exchange.getRequestBody()) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[4096];
            int total = 0;
            int read;
            while ((read = in.read(buffer)) != -1) {
                total += read;
                if (total > MAX_BODY_BYTES) {
                    throw new IllegalArgumentException("Request body exceeds 64 KB limit");
                }
                out.write(buffer, 0, read);
            }
            return out.toString(StandardCharsets.UTF_8);
        }
    }

    private static String asString(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof String s) {
            return s;
        }
        throw new IllegalArgumentException("Expected string field");
    }

    private static String asStringOrEmpty(Object value) {
        return value == null ? "" : asString(value);
    }

    private static boolean asBoolean(Object value) {
        if (value instanceof Boolean b) {
            return b;
        }
        throw new IllegalArgumentException("Expected boolean field");
    }

    private static void sendMethodNotAllowed(HttpExchange exchange, String allowed) throws IOException {
        exchange.getResponseHeaders().set("Allow", allowed);
        sendJson(exchange, 405, Map.of("error", "Method not allowed"));
    }

    private static void sendJson(HttpExchange exchange, int status, Object payload) throws IOException {
        Headers headers = exchange.getResponseHeaders();
        headers.set("Content-Type", "application/json; charset=utf-8");
        headers.set("Cache-Control", "no-store");
        byte[] bytes = JsonCodec.stringify(payload).getBytes(StandardCharsets.UTF_8);
        sendBytes(exchange, status, bytes);
    }

    private static void sendBytes(HttpExchange exchange, int status, byte[] bytes) throws IOException {
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(bytes);
        }
    }

    private static byte[] loadIndexHtml() throws IOException {
        try (InputStream in = TaskBoardServer.class.getResourceAsStream(STATIC_RESOURCE)) {
            if (in != null) {
                return in.readAllBytes();
            }
        }
        if (Files.isRegularFile(STATIC_FALLBACK)) {
            return Files.readAllBytes(STATIC_FALLBACK);
        }
        throw new IOException("Could not locate " + STATIC_RESOURCE);
    }
}
