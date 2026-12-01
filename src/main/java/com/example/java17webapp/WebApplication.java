package com.example.java17webapp;

import com.example.java17webapp.server.TaskBoardServer;

import java.io.IOException;

/**
 * Entry point for the pure Java 17 interactive Task &amp; Notes web application.
 */
public final class WebApplication {

    private static final int DEFAULT_PORT = 8080;

    private WebApplication() {
    }

    public static void main(String[] args) throws IOException, InterruptedException {
        int port = resolvePort(args);
        TaskBoardServer server = new TaskBoardServer(port);
        Runtime.getRuntime().addShutdownHook(new Thread(() -> server.stop(0), "shutdown-hook"));
        server.start();
        System.out.printf("Java %s Task & Notes Board listening on http://localhost:%d%n",
                Runtime.version(), server.port());
        Thread.currentThread().join();
    }

    private static int resolvePort(String[] args) {
        String raw = args.length > 0 ? args[0] : System.getenv("PORT");
        if (raw == null || raw.isBlank()) {
            return DEFAULT_PORT;
        }
        int parsed = Integer.parseInt(raw.trim());
        if (parsed < 0 || parsed > 65535) {
            throw new IllegalArgumentException("Port out of range: " + parsed);
        }
        return parsed;
    }
}
