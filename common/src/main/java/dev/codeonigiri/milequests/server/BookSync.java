package dev.codeonigiri.milequests.server;

import dev.codeonigiri.milequests.data.QuestBook;
import dev.codeonigiri.milequests.net.Messages;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

final class BookSync {
    private record SyncedBook(long revision, boolean editor) {
    }

    private final Map<UUID, SyncedBook> sentBooks = new HashMap<>();
    private long bookRevision;
    private QuestBook book;
    private List<String> errors;
    private List<byte[]> playerPayload;
    private List<byte[]> editorPayload;

    void update(QuestBook book, List<String> errors) {
        this.book = book;
        this.errors = List.copyOf(errors);
        bookRevision++;
        playerPayload = null;
        editorPayload = null;
    }

    boolean needsSync(UUID player, boolean editor) {
        SyncedBook sent = sentBooks.get(player);
        return sent == null || sent.revision() != bookRevision || sent.editor() != editor;
    }

    void send(UUID player, boolean editor, Consumer<byte[]> sender) {
        payload(editor).forEach(sender);
        sentBooks.put(player, new SyncedBook(bookRevision, editor));
    }

    void forget(UUID player) {
        sentBooks.remove(player);
    }

    void clear() {
        sentBooks.clear();
    }

    private List<byte[]> payload(boolean editor) {
        if (editor) {
            if (editorPayload == null) {
                editorPayload = encodeBook(true);
            }
            return editorPayload;
        }
        if (playerPayload == null) {
            playerPayload = encodeBook(false);
        }
        return playerPayload;
    }

    private List<byte[]> encodeBook(boolean editor) {
        Map<String, Object> message = Messages.of("book");
        message.putAll(book.toMap());
        if (editor) {
            message.put("errors", errors);
        }
        return Messages.encode(message);
    }
}
