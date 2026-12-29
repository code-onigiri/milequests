package dev.codeonigiri.milequests.client;

import dev.codeonigiri.milequests.data.Maps;
import dev.codeonigiri.milequests.data.QuestBook;
import dev.codeonigiri.milequests.net.Messages;
import dev.codeonigiri.milequests.progress.Progress;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

/** The client's copy of the quest book and of its player's progress. */
public final class ClientState {
    static QuestBook book = new QuestBook();
    static Progress progress = new Progress();
    static Set<String> claimed = new HashSet<>();
    static List<String> errors = List.of();
    static String team = "";
    static boolean canEdit;
    static int pickerRevision;

    private static Messages.Decoder decoder = new Messages.Decoder();
    private static Consumer<byte[]> sender;
    private static Consumer<View> opener;
    private static QuestView questView;

    private ClientState() {
    }

    public static void init(Consumer<byte[]> send, Consumer<View> open) {
        sender = send;
        opener = open;
    }

    public static void resourcesReloaded() {
        pickerRevision++;
        if (questView != null) {
            questView.invalidateLayout();
        }
    }

    public static void reset() {
        pickerRevision++;
        book = new QuestBook();
        progress = new Progress();
        claimed = new HashSet<>();
        errors = List.of();
        team = "";
        canEdit = false;
        decoder = new Messages.Decoder();
        questView = null;
    }

    public static void receive(byte[] chunk) {
        decoder.accept(chunk, message -> {
            switch (Maps.str(message, "type")) {
                case "book" -> {
                    book = QuestBook.fromMap(message);
                    errors = Maps.strings(message, "errors");
                }
                case "progress" -> readProgress(message);
                case "open" -> open();
                case "completed" -> QuestText.showCompletion(Maps.str(message, "quest"), Maps.str(message, "title"));
                default -> {
                }
            }
        });
    }

    private static void readProgress(Map<String, Object> message) {
        Progress next = new Progress();
        if (message.get("tasks") instanceof Map<?, ?> tasks) {
            tasks.forEach((key, value) -> next.tasks.put(String.valueOf(key), ((Number) value).longValue()));
        }
        next.completed.addAll(Maps.strings(message, "completed"));
        progress = next;
        claimed = new HashSet<>(Maps.strings(message, "claimed"));
        team = Maps.str(message, "team");
        canEdit = Maps.bool(message, "canEdit");
        if (!canEdit) {
            errors = List.of();
        } else if (message.containsKey("errors")) {
            errors = Maps.strings(message, "errors");
        }
    }

    public static void requestOpen() {
        send("open");
    }

    private static void open() {
        if (questView == null) {
            questView = new QuestView();
        }
        opener.accept(questView);
    }

    static void show(View view) {
        opener.accept(view);
    }

    static void send(String type, Object... keysAndValues) {
        Messages.encode(Messages.of(type, keysAndValues)).forEach(sender);
    }
}
