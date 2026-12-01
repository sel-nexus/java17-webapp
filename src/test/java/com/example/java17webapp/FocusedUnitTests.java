package com.example.java17webapp;

import com.example.java17webapp.json.JsonCodec;
import com.example.java17webapp.model.BoardItem;
import com.example.java17webapp.model.BoardItem.ItemKind;
import com.example.java17webapp.model.BoardItem.Priority;
import com.example.java17webapp.store.BoardStore;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

final class FocusedUnitTests {
    private FocusedUnitTests() { }

    static void storeAcceptsLimitsAndRejectsInvalidFieldsWithoutMutation() {
        BoardStore store = new BoardStore(false);
        BoardItem atLimit = store.create(null, " t" + "x".repeat(119) + " ",
                "b".repeat(1000), null, "###" + "g".repeat(32));
        equal(120, atLimit.title().length(), "title at limit after trimming");
        equal(1000, atLimit.body().length(), "body at limit");
        equal(32, atLimit.tag().length(), "tag at limit after # removal");
        equal(ItemKind.TASK, atLimit.kind(), "default kind");
        equal(Priority.MEDIUM, atLimit.priority(), "default priority");
        rejects(() -> store.create(ItemKind.TASK, null, "", Priority.LOW, ""), "null title");
        rejects(() -> store.create(ItemKind.TASK, "  ", "", Priority.LOW, ""), "blank title");
        rejects(() -> store.create(ItemKind.TASK, "t".repeat(121), "", Priority.LOW, ""), "long title");
        rejects(() -> store.create(ItemKind.TASK, "ok", "b".repeat(1001), Priority.LOW, ""), "long body");
        rejects(() -> store.create(ItemKind.TASK, "ok", "", Priority.LOW, "#" + "g".repeat(33)), "long tag");
        equal(1, all(store).size(), "rejected creates do not change state");
    }

    static void storeMutationsPersistAndInvalidUpdatesLeaveItemUnchanged() {
        BoardStore store = new BoardStore(false);
        BoardItem task = store.create(ItemKind.TASK, "Task", "body", Priority.HIGH, "work");
        BoardItem note = store.create(ItemKind.NOTE, "Note", "", Priority.LOW, "");
        store.toggle(task.id());
        equal(true, find(store, task.id()).completed(), "toggle persisted");
        store.toggle(note.id());
        equal(false, find(store, note.id()).completed(), "notes cannot be toggled");
        BoardStore.Patch patch = new BoardStore.Patch(Optional.of(ItemKind.NOTE), Optional.of("  Changed  "),
                Optional.empty(), Optional.of(Priority.LOW), Optional.of(true), Optional.empty());
        store.update(task.id(), patch);
        BoardItem changed = find(store, task.id());
        equal("Changed", changed.title(), "patch persisted");
        equal(ItemKind.NOTE, changed.kind(), "kind persisted");
        equal(false, changed.completed(), "note conversion clears completion");
        BoardStore.Patch bad = new BoardStore.Patch(Optional.empty(), Optional.of(" "), Optional.empty(),
                Optional.empty(), Optional.empty(), Optional.empty());
        rejects(() -> store.update(task.id(), bad), "invalid patch");
        equal(changed, find(store, task.id()), "invalid update leaves item unchanged");
        equal(0, store.clearCompleted(), "notes survive clear");
        equal(true, store.delete(task.id()), "delete existing");
        equal(false, store.delete(task.id()), "delete missing");
        equal(List.of(note), all(store), "only note remains");
        equal(Optional.empty(), store.toggle(999), "missing toggle");
        equal(Optional.empty(), store.update(999, patch), "missing update");
    }

    static void enumsNormalizeAndJsonRejectsMalformedInput() {
        equal(ItemKind.TASK, ItemKind.fromString(" "), "blank kind default");
        equal(ItemKind.NOTE, ItemKind.fromString(" note "), "kind normalization");
        rejects(() -> ItemKind.fromString("other"), "invalid kind");
        equal(Priority.MEDIUM, Priority.fromString(null), "priority default");
        equal(Priority.LOW, Priority.fromString(" low "), "low priority");
        equal(Priority.MEDIUM, Priority.fromString("medium"), "medium priority");
        equal(Priority.HIGH, Priority.fromString("HIGH"), "high priority");
        rejects(() -> Priority.fromString("urgent"), "invalid priority");
        equal(List.of(-2, 2147483648L, 125.0, false), JsonCodec.parseValue("[-2,2147483648,1.25e2,false]"), "numeric and boolean branches");
        equal(Map.of("nested", List.of()), JsonCodec.parseObject("{\"nested\":[]}"), "nested empty array");
        String controls = "\b\f\n\r\t\u0001\\\"";
        equal(controls, JsonCodec.parseValue(JsonCodec.stringify(controls)), "control characters round trip");
        for (String malformed : List.of("{\"x\":1,}", "[1,]", "\"\\q\"", "\"\\u12xz\"", "\"unterminated", "\"x\n\"", "tru", "nul", "1.", "1e+", "-", "9223372036854775808")) {
            rejects(() -> JsonCodec.parseValue(malformed), "malformed JSON " + malformed);
        }
        rejects(() -> JsonCodec.parseValue("\"unfinished\\"), "truncated escape at end of input");
        for (String digits : List.of("", "1", "12", "123")) {
            rejects(() -> JsonCodec.parseValue("\"\\u" + digits), "truncated unicode escape with " + digits.length() + " digits");
        }
    }

    private static List<BoardItem> all(BoardStore store) {
        return store.list(Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty());
    }

    private static BoardItem find(BoardStore store, long id) {
        return all(store).stream().filter(item -> item.id() == id).findFirst().orElseThrow();
    }

    private static void rejects(Runnable action, String name) {
        try { action.run(); } catch (IllegalArgumentException expected) { return; }
        throw new AssertionError("Expected IllegalArgumentException: " + name);
    }

    private static void equal(Object expected, Object actual, String name) {
        if (!Objects.equals(expected, actual)) throw new AssertionError(name + ": expected " + expected + ", got " + actual);
    }
}
