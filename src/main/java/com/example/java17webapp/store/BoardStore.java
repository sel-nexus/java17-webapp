package com.example.java17webapp.store;

import com.example.java17webapp.model.BoardItem;
import com.example.java17webapp.model.BoardItem.BoardStats;
import com.example.java17webapp.model.BoardItem.ItemKind;
import com.example.java17webapp.model.BoardItem.Priority;

import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Thread-safe in-memory store for tasks and notes.
 */
public final class BoardStore {

    public static final int MAX_TITLE_LENGTH = 120;
    public static final int MAX_BODY_LENGTH = 1000;
    public static final int MAX_TAG_LENGTH = 32;

    private final ConcurrentHashMap<Long, BoardItem> items = new ConcurrentHashMap<>();
    private final AtomicLong nextId = new AtomicLong(1);

    public BoardStore() {
        this(true);
    }

    public BoardStore(boolean seedSamples) {
        if (seedSamples) {
            seed();
        }
    }

    public record Patch(
            Optional<ItemKind> kind,
            Optional<String> title,
            Optional<String> body,
            Optional<Priority> priority,
            Optional<Boolean> completed,
            Optional<String> tag
    ) {
    }

    public List<BoardItem> list(
            Optional<ItemKind> kindFilter,
            Optional<Boolean> completedFilter,
            Optional<String> queryFilter,
            Optional<String> tagFilter
    ) {
        String normalizedQuery = queryFilter
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .map(s -> s.toLowerCase(Locale.ROOT))
                .orElse(null);

        String normalizedTag = tagFilter
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .map(s -> s.toLowerCase(Locale.ROOT))
                .orElse(null);

        return items.values().stream()
                .filter(item -> kindFilter.map(k -> item.kind() == k).orElse(true))
                .filter(item -> completedFilter.map(c -> item.completed() == c).orElse(true))
                .filter(item -> normalizedTag == null || item.tag().toLowerCase(Locale.ROOT).equals(normalizedTag))
                .filter(item -> matchesQuery(item, normalizedQuery))
                .sorted(Comparator
                        .comparing(BoardItem::completed)
                        .thenComparing(BoardItem::updatedAt, Comparator.reverseOrder())
                        .thenComparing(BoardItem::id, Comparator.reverseOrder()))
                .toList();
    }

    public List<String> tags() {
        return items.values().stream()
                .map(BoardItem::tag)
                .filter(tag -> !tag.isEmpty())
                .distinct()
                .sorted(String.CASE_INSENSITIVE_ORDER)
                .toList();
    }

    public BoardStats stats() {
        int total = 0;
        int tasks = 0;
        int openTasks = 0;
        int completedTasks = 0;
        int notes = 0;
        for (BoardItem item : items.values()) {
            total++;
            if (item.kind() == ItemKind.TASK) {
                tasks++;
                if (item.completed()) {
                    completedTasks++;
                } else {
                    openTasks++;
                }
            } else {
                notes++;
            }
        }
        return new BoardStats(total, tasks, openTasks, completedTasks, notes);
    }

    public BoardItem create(ItemKind kind, String rawTitle, String rawBody, Priority priority, String rawTag) {
        String title = validateTitle(rawTitle);
        String body = sanitizeText(rawBody, MAX_BODY_LENGTH);
        String tag = sanitizeTag(rawTag);
        ItemKind resolvedKind = kind == null ? ItemKind.TASK : kind;
        Priority resolvedPriority = priority == null ? Priority.MEDIUM : priority;

        long id = nextId.getAndIncrement();
        Instant now = Instant.now();
        BoardItem item = new BoardItem(
                id,
                resolvedKind,
                title,
                body,
                resolvedPriority,
                false,
                tag,
                now,
                now
        );
        items.put(id, item);
        return item;
    }

    public Optional<BoardItem> toggle(long id) {
        return Optional.ofNullable(items.computeIfPresent(id, (key, existing) -> {
            if (existing.kind() != ItemKind.TASK) {
                return existing;
            }
            return new BoardItem(
                    existing.id(),
                    existing.kind(),
                    existing.title(),
                    existing.body(),
                    existing.priority(),
                    !existing.completed(),
                    existing.tag(),
                    existing.createdAt(),
                    Instant.now()
            );
        }));
    }

    public Optional<BoardItem> update(long id, Patch patch) {
        return Optional.ofNullable(items.computeIfPresent(id, (key, existing) -> {
            ItemKind kind = patch.kind().orElse(existing.kind());
            String title = patch.title().map(BoardStore::validateTitle).orElse(existing.title());
            String body = patch.body().map(b -> sanitizeText(b, MAX_BODY_LENGTH)).orElse(existing.body());
            Priority priority = patch.priority().orElse(existing.priority());
            boolean completed = kind == ItemKind.NOTE ? false : patch.completed().orElse(existing.completed());
            String tag = patch.tag().map(BoardStore::sanitizeTag).orElse(existing.tag());
            return new BoardItem(
                    existing.id(),
                    kind,
                    title,
                    body,
                    priority,
                    completed,
                    tag,
                    existing.createdAt(),
                    Instant.now()
            );
        }));
    }

    public boolean delete(long id) {
        return items.remove(id) != null;
    }

    public int clearCompleted() {
        int removed = 0;
        for (BoardItem item : items.values()) {
            if (item.kind() == ItemKind.TASK && item.completed() && items.remove(item.id(), item)) {
                removed++;
            }
        }
        return removed;
    }

    private void seed() {
        create(ItemKind.TASK, "Try  HttpServer endpoints",
                "Inspect /api/health and /api/items powered solely by the JDK standard library.",
                Priority.HIGH, "java");
        BoardItem doneTask = create(ItemKind.TASK, "Remove external web framework dependencies",
                "Zero Spring Boot or third-party runtime JARs required.",
                Priority.MEDIUM, "setup");
        toggle(doneTask.id());
        create(ItemKind.NOTE, "Keyboard shortcuts",
                "Press '/' to jump to live search, or click Edit on any card to update priority and tags.",
                Priority.LOW, "tips");
    }

    private static boolean matchesQuery(BoardItem item, String query) {
        if (query == null) {
            return true;
        }
        return item.title().toLowerCase(Locale.ROOT).contains(query)
                || item.body().toLowerCase(Locale.ROOT).contains(query)
                || item.tag().toLowerCase(Locale.ROOT).contains(query);
    }

    private static String validateTitle(String rawTitle) {
        if (rawTitle == null || rawTitle.isBlank()) {
            throw new IllegalArgumentException("Title must not be blank");
        }
        String trimmed = rawTitle.trim();
        if (trimmed.length() > MAX_TITLE_LENGTH) {
            throw new IllegalArgumentException("Title exceeds " + MAX_TITLE_LENGTH + " characters");
        }
        return trimmed;
    }

    private static String sanitizeText(String raw, int maxLength) {
        if (raw == null) {
            return "";
        }
        String trimmed = raw.trim();
        if (trimmed.length() > maxLength) {
            throw new IllegalArgumentException("Text exceeds " + maxLength + " characters");
        }
        return trimmed;
    }

    private static String sanitizeTag(String rawTag) {
        if (rawTag == null) {
            return "";
        }
        String cleaned = rawTag.trim().replaceAll("^#+", "");
        if (cleaned.length() > MAX_TAG_LENGTH) {
            throw new IllegalArgumentException("Tag exceeds " + MAX_TAG_LENGTH + " characters");
        }
        return cleaned;
    }
}
