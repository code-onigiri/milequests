package dev.codeonigiri.milequests;

import dev.codeonigiri.milequests.data.QuestBook;
import dev.codeonigiri.milequests.data.QuestStore;
import dev.codeonigiri.milequests.net.Messages;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static dev.codeonigiri.milequests.QuestStoreTest.awaitReload;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class QuestTranslationTest {
    private static final String TITLE = "quest.welcome.title";
    private static final String SUBTITLE = "quest.welcome.subtitle";
    private static final String DESCRIPTION = "quest.welcome.description";

    @TempDir
    Path root;

    @Test
    void loadsLocaleFilesAndResolvesFallbacksAfterPacketRoundTrip() throws IOException {
        QuestStore store = sample();
        writeLocale("en_us", "{\"quest.welcome.title\": \"English\", \"quest.welcome.subtitle\": \"Sub\"}");
        writeLocale("ja_jp", "{\"quest.welcome.title\": \"ようこそ\", \"quest.welcome.subtitle\": \"\"}");
        store.reload();
        assertTrue(store.errors().isEmpty());

        AtomicReference<QuestBook> received = new AtomicReference<>();
        Messages.Decoder decoder = new Messages.Decoder();
        Messages.encode(store.book().toMap()).forEach(chunk ->
                decoder.accept(chunk, message -> received.set(QuestBook.fromMap(message))));
        QuestBook book = received.get();
        assertEquals(store.book().toMap(), book.toMap());
        assertEquals("ようこそ", book.text("ja_jp", TITLE, "Welcome"));
        assertEquals("Sub", book.text("ja_jp", SUBTITLE, "Original subtitle"));
        assertEquals("English", book.text("fr_fr", TITLE, "Welcome"));
        assertEquals("Original description", book.text("ja_jp", DESCRIPTION, "Original description"));
        assertEquals("Welcome", QuestBook.fromMap(Map.of()).text("ja_jp", TITLE, "Welcome"));
    }

    @Test
    void hotReloadsAddedEditedAndDeletedLocales() throws IOException {
        QuestStore store = sample();
        assertFalse(store.reloadIfChanged());
        Path file = writeLocale("ja_jp", "{\"quest.welcome.title\": \"First\"}");
        awaitReload(store);
        assertEquals("First", store.book().text("ja_jp", TITLE, ""));
        Files.writeString(file, "{\"quest.welcome.title\": \"Second title\"}");
        awaitReload(store);
        assertEquals("Second title", store.book().text("ja_jp", TITLE, ""));
        Files.delete(file);
        awaitReload(store);
        assertEquals("Welcome", store.book().text("ja_jp", TITLE, "Welcome"));
        assertFalse(store.reloadIfChanged());
    }

    @Test
    void keepsLastGoodTranslationsAndRejectsWritesWhenLocaleFileIsBroken() throws IOException {
        QuestStore store = sample();
        store.saveTranslations("ja_jp", Map.of(TITLE, "ようこそ"));
        for (String bad : List.of("", "{unfinished", "{\"quest.welcome.title\": 42}",
                "{\"x\": \"y\"} {}", "{\"x\": \"\\" + "uZZZZ\"}")) {
            Path file = writeLocale("ja_jp", bad);
            store.reload();
            assertEquals("ようこそ", store.book().text("ja_jp", TITLE, ""));
            assertEquals(1, store.errors().size());
            assertTrue(store.errors().get(0).startsWith("lang/ja_jp.json:"));
            assertThrows(IllegalArgumentException.class, () -> store.saveTranslations("ja_jp", Map.of(TITLE, "New")));
            assertThrows(IllegalArgumentException.class, () -> store.exportTranslations("ja_jp"));
            assertEquals(bad, Files.readString(file));
        }
        writeLocale("ja_jp", "{}");
        writeLocale("JA_JP", "{}");
        store.reload();
        assertEquals(Map.of(), store.book().translations("ja_jp"));
        assertTrue(store.errors().get(0).startsWith("lang/JA_JP.json:"));
    }

    @Test
    void savesLocaleUpdatesWithoutOverwritingUnchangedKeys() throws IOException {
        QuestStore store = sample();
        writeLocale("ja_jp", "{\"quest.welcome.title\": \"Old\", \"quest.welcome.subtitle\": \"Keep\"}");
        store.saveTranslations("ja_jp", Map.of(TITLE, "ようこそ", DESCRIPTION, "最初\n\n次"));
        assertEquals(Map.of(TITLE, "ようこそ", SUBTITLE, "Keep", DESCRIPTION, "最初\n\n次"),
                store.book().translations("ja_jp"));
        assertTrue(Files.readString(root.resolve("lang/ja_jp.json")).contains("\n  \""));
        store.saveTranslations("ja_jp", Map.of(TITLE, ""));
        assertEquals("Welcome", store.book().text("ja_jp", TITLE, "Welcome"));
        assertFalse(store.book().translations("ja_jp").containsKey(TITLE));
        assertThrows(IllegalArgumentException.class, () -> store.saveTranslations("../ja_jp", Map.of()));
    }

    @Test
    void rejectsStaleTranslationSavesAndAcceptsFreshOnes() {
        QuestStore store = sample();
        Map<String, String> emptyBase = Map.of(TITLE, "", SUBTITLE, "");
        store.requireTranslationsUnchanged("ja_jp", emptyBase);
        store.saveTranslations("ja_jp", Map.of(TITLE, "First"));

        IllegalArgumentException error = assertThrows(IllegalArgumentException.class, () -> {
            store.requireTranslationsUnchanged("ja_jp", emptyBase);
            store.saveTranslations("ja_jp", Map.of(TITLE, "Stale"));
        });
        assertEquals("Changed since you opened it, so nothing was saved. Open it again.", error.getMessage());
        assertEquals("First", store.book().translations("ja_jp").get(TITLE));

        Map<String, String> freshBase = Map.of(TITLE, "First", SUBTITLE, "");
        store.saveTranslations("ja_jp", Map.of(DESCRIPTION, "Unrelated edit"));
        store.requireTranslationsUnchanged("ja_jp", freshBase);
        store.saveTranslations("ja_jp", Map.of(TITLE, "Second"));
        assertEquals(Map.of(TITLE, "Second", DESCRIPTION, "Unrelated edit"), store.book().translations("ja_jp"));
    }

    @Test
    void exportsSourceTextAndCountsOnlyMissingNonEmptySourceEntries() throws IOException {
        QuestStore store = sample();
        assertEquals(5, store.missingTranslations("ja_jp"));
        store.saveTranslations("ja_jp", Map.of(TITLE, "ようこそ", "custom", "Keep"));
        assertEquals(4, store.missingTranslations("ja_jp"));
        QuestStore.TranslationExport first = store.exportTranslations("ja_jp");
        assertEquals(root.resolve("lang/ja_jp.json"), first.file());
        assertEquals(5, first.added());
        assertEquals(7, first.total());
        assertEquals(Map.of(
                "chapter.start.title", "Start",
                TITLE, "ようこそ",
                SUBTITLE, "",
                DESCRIPTION, "Line one\n\nLine two",
                "quest.welcome.task.check.title", "Check this",
                "quest.welcome.reward.prize.title", "My prize",
                "custom", "Keep"), store.book().translations("ja_jp"));
        assertEquals(0, store.missingTranslations("ja_jp"));
        assertEquals(0, store.exportTranslations("ja_jp").added());
        assertThrows(IllegalArgumentException.class, () -> store.exportTranslations("JA_JP"));
        assertThrows(IllegalArgumentException.class, () -> store.missingTranslations(""));
    }

    private QuestStore sample() {
        QuestStore store = new QuestStore(root);
        store.saveChapter("start", Map.of("title", "Start"));
        store.saveQuest("start", "welcome", Map.of(
                "title", "Welcome",
                "description", List.of("Line one", "", "Line two"),
                "tasks", List.of(Map.of("id", "check", "type", "checkbox", "title", "Check this"),
                        Map.of("id", "no_title", "type", "checkbox")),
                "rewards", List.of(Map.of("id", "prize", "type", "xp", "title", "My prize"))));
        return store;
    }

    private Path writeLocale(String locale, String text) throws IOException {
        Path lang = Files.createDirectories(root.resolve("lang"));
        return Files.writeString(lang.resolve(locale + ".json"), text);
    }
}
