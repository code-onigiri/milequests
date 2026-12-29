package dev.codeonigiri.milequests.server;

import dev.codeonigiri.milequests.data.QuestBook;
import dev.codeonigiri.milequests.net.Messages;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BookSyncTest {
    @Test
    void tracksRevisionsPerPlayerAndClearsDisconnectedPlayers() {
        BookSync sync = new BookSync();
        UUID first = new UUID(0, 1);
        UUID second = new UUID(0, 2);
        sync.update(new QuestBook(), List.of());

        assertFalse(sync.isCurrent(first));
        sync.send(first, false, ignored -> {});
        assertTrue(sync.isCurrent(first));
        assertFalse(sync.isCurrent(second));
        sync.update(new QuestBook(), List.of());
        assertFalse(sync.isCurrent(first));
        sync.send(first, true, ignored -> {});
        sync.send(second, false, ignored -> {});
        sync.forget(first);
        assertFalse(sync.isCurrent(first));
        assertTrue(sync.isCurrent(second));
        sync.clear();
        assertFalse(sync.isCurrent(second));
    }

    @Test
    void reusesPayloadBytesWithinEachPermissionLevelButNotAcrossRevisions() {
        BookSync sync = new BookSync();
        QuestBook book = new QuestBook();
        sync.update(book, List.of("bad quest"));
        byte[] player = payload(sync, new UUID(0, 1), false);
        byte[] editor = payload(sync, new UUID(0, 2), true);
        assertSame(player, payload(sync, new UUID(0, 3), false));
        assertSame(editor, payload(sync, new UUID(0, 4), true));
        assertFalse(decode(player).containsKey("errors"));
        assertEquals(List.of("bad quest"), decode(editor).get("errors"));

        sync.update(book, List.of());
        assertNotSame(player, payload(sync, new UUID(0, 1), false));
        byte[] updatedEditor = payload(sync, new UUID(0, 2), true);
        assertNotSame(editor, updatedEditor);
        assertEquals(List.of(), decode(updatedEditor).get("errors"));
    }

    @Test
    void doesNotMarkTheRevisionSentWhenDeliveryFails() {
        BookSync sync = new BookSync();
        UUID player = new UUID(0, 1);
        sync.update(new QuestBook(), List.of());
        assertThrows(IllegalStateException.class, () -> sync.send(player, false, ignored -> {
            throw new IllegalStateException("could not send");
        }));
        assertFalse(sync.isCurrent(player));
    }

    private static byte[] payload(BookSync sync, UUID player, boolean editor) {
        List<byte[]> chunks = new ArrayList<>();
        sync.send(player, editor, chunks::add);
        assertEquals(1, chunks.size());
        return chunks.get(0);
    }

    private static Map<String, Object> decode(byte[] payload) {
        List<Map<String, Object>> messages = new ArrayList<>();
        new Messages.Decoder().accept(payload, messages::add);
        return messages.get(0);
    }
}
