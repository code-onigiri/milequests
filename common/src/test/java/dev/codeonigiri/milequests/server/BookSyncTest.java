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

        assertTrue(sync.needsSync(first, false));
        sync.send(first, false, ignored -> {});
        assertFalse(sync.needsSync(first, false));
        assertTrue(sync.needsSync(second, false));
        sync.update(new QuestBook(), List.of());
        assertTrue(sync.needsSync(first, false));
        sync.send(first, true, ignored -> {});
        sync.send(second, false, ignored -> {});
        sync.forget(first);
        assertTrue(sync.needsSync(first, true));
        assertFalse(sync.needsSync(second, false));
        sync.clear();
        assertTrue(sync.needsSync(second, false));
    }

    @Test
    void resendsTheCurrentRevisionWhenEditPermissionChanges() {
        BookSync sync = new BookSync();
        UUID player = new UUID(0, 1);
        sync.update(new QuestBook(), List.of("bad quest"));
        assertFalse(decode(payload(sync, player, false)).containsKey("errors"));
        assertFalse(sync.needsSync(player, false));

        assertTrue(sync.needsSync(player, true));
        assertEquals(List.of("bad quest"), decode(payload(sync, player, true)).get("errors"));
        assertFalse(sync.needsSync(player, true));

        assertTrue(sync.needsSync(player, false));
        assertFalse(decode(payload(sync, player, false)).containsKey("errors"));
        assertFalse(sync.needsSync(player, false));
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
        assertTrue(sync.needsSync(player, false));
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
