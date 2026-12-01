package com.example.java17webapp.model;

import java.time.Instant;
import java.util.Locale;

/**
 * Immutable representation of a task or note item on the board.
 */
public record BoardItem(
        long id,
        ItemKind kind,
        String title,
        String body,
        Priority priority,
        boolean completed,
        String tag,
        Instant createdAt,
        Instant updatedAt
) {
    public enum ItemKind {
        TASK,
        NOTE;

        public static ItemKind fromString(String raw) {
            if (raw == null || raw.isBlank()) {
                return TASK;
            }
            return switch (raw.trim().toUpperCase(Locale.ROOT)) {
                case "TASK" -> TASK;
                case "NOTE" -> NOTE;
                default -> throw new IllegalArgumentException("Invalid kind: " + raw);
            };
        }
    }

    public enum Priority {
        LOW,
        MEDIUM,
        HIGH;

        public static Priority fromString(String raw) {
            if (raw == null || raw.isBlank()) {
                return MEDIUM;
            }
            return switch (raw.trim().toUpperCase(Locale.ROOT)) {
                case "LOW" -> LOW;
                case "MEDIUM" -> MEDIUM;
                case "HIGH" -> HIGH;
                default -> throw new IllegalArgumentException("Invalid priority: " + raw);
            };
        }
    }

    public record BoardStats(
            int total,
            int tasks,
            int openTasks,
            int completedTasks,
            int notes
    ) {
    }
}
