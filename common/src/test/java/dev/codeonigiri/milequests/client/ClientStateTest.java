package dev.codeonigiri.milequests.client;

import dev.codeonigiri.milequests.net.Messages;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

class ClientStateTest {
    @AfterEach
    void resetClientState() {
        ClientState.reset();
        ClientState.init(null, null);
    }

    @Test
    void openingWaitsForTheServersCurrentEditPermission() {
        Messages.Decoder requests = new Messages.Decoder();
        List<Map<String, Object>> sent = new ArrayList<>();
        ClientState.init(chunk -> requests.accept(chunk, sent::add), view -> fail("Opened before the server replied"));

        assertFalse(ClientState.canEdit);
        ClientState.requestOpen();
        assertEquals(List.of(Messages.of("open")), sent);
        receive("progress", "canEdit", true);
        assertTrue(ClientState.canEdit);

        ClientState.requestOpen();
        assertEquals(List.of(Messages.of("open"), Messages.of("open")), sent);
        receive("progress", "canEdit", false);
        assertFalse(ClientState.canEdit);
    }

    private static void receive(String type, Object... keysAndValues) {
        Messages.encode(Messages.of(type, keysAndValues)).forEach(ClientState::receive);
    }
}
