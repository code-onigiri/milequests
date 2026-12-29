package dev.codeonigiri.milequests;

import dev.codeonigiri.milequests.data.Chapter;
import dev.codeonigiri.milequests.data.EntryType;
import dev.codeonigiri.milequests.data.Maps;
import dev.codeonigiri.milequests.data.Quest;
import dev.codeonigiri.milequests.data.QuestBook;
import dev.codeonigiri.milequests.data.QuestStore;
import dev.codeonigiri.milequests.data.Toml;
import dev.codeonigiri.milequests.net.Messages;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class QuestStoreTest {
    private static final String QUEST = """
            title = "Wood \\"first\\""
            x = 1
            y = -2
            dependencies = [
                "a",
            ]
            description = [
                "line one",
                "日本語",
            ]
            custom_key = "kept"

            [[rewards]]
            id = "r1"
            type = "choice"

            [[rewards.entries]]
            type = "xp"
            amount = 5

            [[tasks]]
            id = "t1"
            type = "item"
            consume = true
            count = 4
            item = "minecraft:oak_log"
            """;

    @TempDir
    Path root;

    @Test
    void writingIsCanonicalAndKeepsUnknownKeys() {
        Map<String, Object> parsed = Toml.parse(QUEST);
        String written = Toml.write(parsed);
        assertEquals(parsed, Toml.parse(written));
        assertEquals(written, Toml.write(Toml.parse(written)));
        assertTrue(written.startsWith("title = \"Wood \\\"first\\\"\"\nx = 1\ny = -2\ndependencies = [\n    \"a\",\n]\n"));
        assertTrue(written.contains("custom_key = \"kept\""));
        assertTrue(written.contains("[[rewards.entries]]"));
    }

    @Test
    void questAppearanceHasDefaultsAndBounds() {
        Quest missing = Quest.of("q", "c", Map.of());
        assertEquals("square", missing.shape());
        assertEquals(1.0, missing.size());
        for (String shape : List.of("square", "rsquare", "circle", "diamond", "pentagon", "hexagon", "octagon")) {
            Quest custom = Quest.of("q", "c", Map.of("shape", shape, "size", 1.75));
            assertEquals(shape, custom.shape());
            assertEquals(1.75, custom.size());
        }
        assertEquals("square", Quest.of("q", "c", Map.of("shape", " ")).shape());
        assertEquals("square", Quest.of("q", "c", Map.of("shape", "star")).shape());
        assertEquals(0.5, Quest.of("q", "c", Map.of("size", 0.2)).size());
        assertEquals(3.0, Quest.of("q", "c", Map.of("size", 6L)).size());
        assertEquals(1.0, Quest.of("q", "c", Map.of("size", "2")).size());
        assertEquals(1.0, Quest.of("q", "c", Map.of("size", Double.NaN)).size());
    }

    @Test
    void sizeInputClampsFiniteValuesAndKeepsThePreviousValueForInvalidText() {
        assertEquals(1.25, Quest.sizeInput(" 1.25 ", 2));
        assertEquals(0.5, Quest.sizeInput(".1", 2));
        assertEquals(3.0, Quest.sizeInput("9", 2));
        assertEquals(1.0, Quest.sizeInput(" ", 2));
        assertEquals(2.0, Quest.sizeInput(null, 2));
        assertEquals(2.0, Quest.sizeInput("-", 2));
        assertEquals(2.0, Quest.sizeInput("NaN", 2));
        assertEquals(2.0, Quest.sizeInput("Infinity", 2));
    }

    @Test
    void questAppearanceKeysFollowCoordinates() {
        String expected = """
                x = 4
                y = 5
                shape = "circle"
                size = 1.25
                dependencies = []
                """;
        assertEquals(expected, Toml.write(Map.of(
                "size", 1.25, "y", 5, "dependencies", List.of(), "shape", "circle", "x", 4)));
        assertEquals(List.of("x", "y", "shape", "size", "dependencies"),
                List.copyOf(Toml.parse(expected).keySet()));
    }

    @Test
    void newEntriesLeaveOutEmptyDefaults() {
        assertEquals(List.of("id", "type"), List.copyOf(EntryType.TASKS.get("checkbox").create().keySet()));
        assertFalse(EntryType.REWARDS.get("item").create().containsKey("team"));
    }

    @Test
    void savesOneFilePerQuestAndReloadsExternalChanges() throws IOException {
        QuestStore store = new QuestStore(root);
        store.saveChapter("start", Map.of("title", "Start", "order", 1L));
        store.saveQuest("start", "a", Map.of("title", "A"));
        store.saveQuest("start", "b", Map.of("title", "B", "dependencies", List.of("a")));
        Path a = root.resolve("chapters/start/a.toml");
        assertTrue(Files.exists(root.resolve("chapters/start/chapter.toml")));
        assertEquals("title = \"A\"\n", Files.readString(a));
        assertFalse(store.reloadIfChanged());

        Files.writeString(a, "title = \"Changed outside\"\n");
        assertTrue(store.reloadIfChanged());
        assertEquals("Changed outside", store.book().quests().get("a").title());
        assertFalse(store.reloadIfChanged());
    }

    @Test
    void chapterParentsPersistAndSyncWhileBlankParentsAreOmitted() throws IOException {
        QuestStore store = new QuestStore(root);
        store.saveChapter("parent", Map.of());
        store.saveChapter("child", Map.of("parent", "parent"));
        Path child = root.resolve("chapters/child/chapter.toml");
        assertEquals("parent", Toml.parse(Files.readString(child)).get("parent"));
        QuestStore reopened = new QuestStore(root);
        reopened.reload();
        assertEquals("parent", reopened.book().chapters().get("child").parent());
        AtomicReference<QuestBook> synced = new AtomicReference<>();
        Messages.Decoder decoder = new Messages.Decoder();
        Messages.encode(reopened.book().toMap()).forEach(chunk -> decoder.accept(chunk,
                message -> synced.set(QuestBook.fromMap(message))));
        assertEquals("parent", synced.get().chapters().get("child").parent());
        store.saveChapter("child", Map.of("parent", "  "));
        assertFalse(Toml.parse(Files.readString(child)).containsKey("parent"));
        assertEquals("", store.book().chapters().get("child").parent());
    }

    @Test
    void chapterTreeOrdersSiblingsAndKeepsOrphansAndCyclesVisible() {
        QuestBook book = new QuestBook(List.of(
                new Chapter("root", Map.of("order", 1L)),
                new Chapter("late-child", Map.of("parent", "root", "order", 2L)),
                new Chapter("first-child", Map.of("parent", "root", "order", 2L)),
                new Chapter("grandchild", Map.of("parent", "first-child")),
                new Chapter("orphan", Map.of("parent", "missing")),
                new Chapter("cycle-a", Map.of("parent", "cycle-b")),
                new Chapter("cycle-b", Map.of("parent", "cycle-a")),
                new Chapter("cycle-child", Map.of("parent", "cycle-a"))));
        var tree = book.chapterTree(Set.of());
        assertEquals(List.of("cycle-a", "cycle-child", "cycle-b", "orphan", "root", "first-child",
                "grandchild", "late-child"), tree.stream().map(entry -> entry.chapter().id()).toList());
        assertEquals(List.of(0, 1, 0, 0, 0, 1, 2, 1), tree.stream().map(QuestBook.ChapterEntry::depth).toList());
        assertEquals(List.of("cycle-a", "root", "first-child"), tree.stream().filter(QuestBook.ChapterEntry::hasChildren)
                .map(entry -> entry.chapter().id()).toList());
        assertEquals(List.of("cycle-a", "cycle-b", "orphan", "root"), book.chapterTree(Set.of("cycle-a", "root"))
                .stream().map(entry -> entry.chapter().id()).toList());
        assertTrue(new QuestBook().chapterTree(Set.of()).isEmpty());
    }

    @Test
    void rejectsInvalidMissingAndCyclicChapterParents() {
        QuestStore store = new QuestStore(root);
        store.saveChapter("parent", Map.of());
        store.saveChapter("child", Map.of("parent", "parent"));
        for (String parent : List.of("../parent", "missing", "parent", "child")) {
            assertThrows(IllegalArgumentException.class, () -> store.saveChapter("parent", Map.of("parent", parent)));
        }
        assertEquals("", store.book().chapters().get("parent").parent());
    }

    @Test
    void deletingChapterPromotesDirectChildren() throws IOException {
        QuestStore store = new QuestStore(root);
        store.saveChapter("root", Map.of());
        store.saveChapter("middle", Map.of("parent", "root"));
        store.saveChapter("child", Map.of("parent", "middle", "title", "Child"));
        store.saveChapter("leaf", Map.of("parent", "child"));
        store.saveQuest("child", "keep", Map.of());
        store.deleteChapter("middle");
        assertEquals("root", store.book().chapters().get("child").parent());
        assertEquals("child", store.book().chapters().get("leaf").parent());
        assertTrue(store.book().quests().containsKey("keep"));
        store.deleteChapter("root");
        assertEquals(Map.of("title", "Child"),
                Toml.parse(Files.readString(root.resolve("chapters/child/chapter.toml"))));
    }

    @Test
    void deletingChapterWithUnreadableChildChangesNothing() throws IOException {
        QuestStore store = new QuestStore(root);
        store.saveChapter("parent", Map.of());
        store.saveChapter("child", Map.of("parent", "parent"));
        store.saveQuest("parent", "a", Map.of());
        store.saveQuest("child", "b", Map.of("dependencies", List.of("a")));
        Path child = root.resolve("chapters/child/chapter.toml");
        String conflicted = "<<<<<<< HEAD\n";
        Files.writeString(child, conflicted);
        store.reload();
        assertThrows(IllegalArgumentException.class, () -> store.deleteChapter("parent"));
        assertTrue(Files.exists(root.resolve("chapters/parent/a.toml")));
        assertEquals(conflicted, Files.readString(child));
        assertEquals(List.of("a"), store.book().quests().get("b").dependencies());
    }

    @Test
    void brokenFileKeepsLastGoodVersionAndIsNotOverwritten() throws IOException {
        QuestStore store = new QuestStore(root);
        store.saveChapter("start", Map.of());
        store.saveQuest("start", "a", Map.of("title", "A"));
        Path a = root.resolve("chapters/start/a.toml");
        String conflicted = "<<<<<<< HEAD\ntitle = \"x\"\n=======\n";
        Files.writeString(a, conflicted);
        store.reload();
        assertEquals("A", store.book().quests().get("a").title());
        assertEquals(1, store.errors().size());
        assertThrows(IllegalArgumentException.class, () -> store.saveQuest("start", "a", Map.of()));
        assertEquals(conflicted, Files.readString(a));
    }

    @Test
    void valuesThatCannotBeSentAreLoadErrors() throws IOException {
        QuestStore store = new QuestStore(root);
        store.saveChapter("start", Map.of());
        for (String value : List.of("inf", "nan", "2026-01-01")) {
            Files.writeString(root.resolve("chapters/start/a.toml"), "x = " + value + "\n");
            store.reload();
            assertEquals(1, store.errors().size(), value);
            Messages.encode(store.book().toMap());
        }
    }

    @Test
    void rejectsPathsCyclesAndUnknownChapters() {
        QuestStore store = new QuestStore(root);
        store.saveChapter("start", Map.of());
        store.saveQuest("start", "a", Map.of());
        store.saveQuest("start", "b", Map.of("dependencies", List.of("a")));
        assertThrows(IllegalArgumentException.class, () -> store.saveQuest("start", "../x", Map.of()));
        assertThrows(IllegalArgumentException.class, () -> store.saveChapter("..", Map.of()));
        assertThrows(IllegalArgumentException.class, () -> store.saveQuest("start", "chapter", Map.of()));
        assertThrows(IllegalArgumentException.class, () -> store.saveQuest("missing", "c", Map.of()));
        assertThrows(IllegalArgumentException.class,
                () -> store.saveQuest("start", "a", Map.of("dependencies", List.of("b"))));
    }

    @Test
    void deletingRemovesReferences() {
        QuestStore store = new QuestStore(root);
        store.saveChapter("one", Map.of());
        store.saveChapter("two", Map.of());
        store.saveQuest("one", "a", Map.of());
        store.saveQuest("two", "b", Map.of("dependencies", List.of("a")));
        store.deleteChapter("one");
        assertEquals(List.of("two"), List.copyOf(store.book().chapters().keySet()));
        assertEquals(List.of(), store.book().quests().get("b").dependencies());
    }

    @Test
    void deletionThatCannotUnlinkEveryDependentChangesNothing() throws IOException {
        QuestStore store = new QuestStore(root);
        store.saveChapter("start", Map.of());
        store.saveQuest("start", "a", Map.of());
        store.saveQuest("start", "b", Map.of("dependencies", List.of("a")));
        store.saveQuest("start", "c", Map.of("dependencies", List.of("a")));
        Path b = root.resolve("chapters/start/b.toml");
        String before = Files.readString(b);
        Files.writeString(root.resolve("chapters/start/c.toml"), "<<<<<<< HEAD\n");
        store.reload();

        assertThrows(IllegalArgumentException.class, () -> store.deleteQuest("a"));
        assertEquals(before, Files.readString(b));
        assertTrue(Files.exists(root.resolve("chapters/start/a.toml")));
    }

    @Test
    void savingFromAStaleFormIsRejected() throws IOException {
        QuestStore store = new QuestStore(root);
        store.saveChapter("start", Map.of("title", "Start", "order", 1L));
        store.saveQuest("start", "a", Map.of("title", "A", "x", 2L, "tasks", List.of(Map.of("type", "checkbox"))));
        AtomicReference<Map<String, Object>> received = new AtomicReference<>();
        Messages.Decoder decoder = new Messages.Decoder();
        Messages.encode(store.book().toMap()).forEach(chunk -> decoder.accept(chunk, received::set));
        QuestBook opened = QuestBook.fromMap(received.get());
        store.requireQuestUnchanged("a", opened.quests().get("a").data());
        store.requireChapterUnchanged("start", opened.chapters().get("start").data());
        store.requireQuestUnchanged("new", null);

        Files.writeString(root.resolve("chapters/start/a.toml"), "title = \"Newer\"\n");
        store.reload();
        assertThrows(IllegalArgumentException.class,
                () -> store.requireQuestUnchanged("a", opened.quests().get("a").data()));
        store.deleteQuest("a");
        assertThrows(IllegalArgumentException.class,
                () -> store.requireQuestUnchanged("a", opened.quests().get("a").data()));
    }

    @Test
    void messagesOverTheLimitAreDroppedEvenWhenTheyCompressWell() {
        Messages.Decoder decoder = new Messages.Decoder();
        AtomicReference<Map<String, Object>> received = new AtomicReference<>();
        Messages.encode(Messages.of("check", "quest", "a".repeat(100_000)))
                .forEach(chunk -> decoder.accept(chunk, 4096, received::set));
        assertEquals(null, received.get());
        Messages.encode(Messages.of("check", "quest", "a"))
                .forEach(chunk -> decoder.accept(chunk, 4096, received::set));
        assertEquals("a", received.get().get("quest"));
    }

    @Test
    void savingAFormOnlyPrunesItsOwnFields() {
        Map<String, Object> data = new java.util.LinkedHashMap<>(Map.of("title", "", "hidden", false, "note", ""));
        Maps.removeEmpty(data, List.of("title"));
        assertEquals(Map.of("hidden", false, "note", ""), data);
    }

    @Test
    void bookSurvivesTheWireInChunks() {
        QuestStore store = new QuestStore(root);
        store.saveChapter("start", Map.of("title", "Start"));
        StringBuilder noise = new StringBuilder();
        java.util.Random random = new java.util.Random(1);
        for (int i = 0; i < 100_000; i++) {
            noise.append((char) ('!' + random.nextInt(90)));
        }
        store.saveQuest("start", "a", Map.of("x", 3L, "subtitle", noise.toString()));
        List<byte[]> chunks = Messages.encode(store.book().toMap());
        assertTrue(chunks.size() > 1);
        AtomicReference<Map<String, Object>> received = new AtomicReference<>();
        Messages.Decoder decoder = new Messages.Decoder();
        chunks.forEach(chunk -> decoder.accept(chunk, received::set));
        QuestBook book = QuestBook.fromMap(received.get());
        assertEquals(3, book.quests().get("a").x());
        assertEquals(noise.toString(), book.quests().get("a").data().get("subtitle"));
    }
}
