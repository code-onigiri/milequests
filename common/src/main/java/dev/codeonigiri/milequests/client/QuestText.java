package dev.codeonigiri.milequests.client;

import dev.codeonigiri.milequests.data.Chapter;
import dev.codeonigiri.milequests.data.Maps;
import dev.codeonigiri.milequests.data.Quest;
import dev.codeonigiri.milequests.data.Translations;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;

final class QuestText {
    private QuestText() {
    }

    static String locale() {
        return Minecraft.getInstance().getLanguageManager().getSelected().toLowerCase(Locale.ROOT);
    }

    private static String text(String key, String fallback) {
        return ClientState.book.text(locale(), key, fallback);
    }

    static Component chapter(Chapter chapter) {
        return Component.literal(text(Translations.chapterKey(chapter.id()), chapter.title()));
    }

    static Component title(String quest, String fallback) {
        String title = text(Translations.questKey(quest, "title"), fallback);
        return title.isEmpty() ? Component.translatable("milequests.untitled") : Component.literal(title);
    }

    static void showCompletion(String quest, String fallback) {
        var player = Minecraft.getInstance().player;
        if (player != null) {
            player.displayClientMessage(Component.translatable("milequests.completed", title(quest, fallback)), false);
        }
    }

    static String subtitle(Quest quest) {
        return text(Translations.questKey(quest.id(), "subtitle"), Maps.str(quest.data(), "subtitle"));
    }

    static List<String> description(Quest quest) {
        String translated = text(Translations.questKey(quest.id(), "description"), "");
        return translated.isEmpty() ? Maps.strings(quest.data(), "description") : Arrays.asList(translated.split("\\n", -1));
    }

    static String entryTitle(String quest, String kind, Map<String, Object> entry) {
        String fallback = Maps.str(entry, "title");
        return quest == null || fallback.isEmpty() ? fallback : text(Translations.entryKey(quest, kind, entry), fallback);
    }
}
