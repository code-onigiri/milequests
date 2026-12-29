package dev.codeonigiri.milequests.neoforge;

import com.mojang.blaze3d.platform.InputConstants;
import dev.codeonigiri.milequests.client.ClientState;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.RegisterClientReloadListenersEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.lwjgl.glfw.GLFW;

final class NeoForgeClient {
    private static final KeyMapping OPEN = new KeyMapping(
            "key.milequests.open", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_J, "key.categories.milequests");

    private NeoForgeClient() {
    }

    static void register(IEventBus modBus) {
        ClientState.init(NeoForgeNetwork::sendToServer,
                view -> Minecraft.getInstance().setScreen(new ViewScreen(view)));
        modBus.addListener((RegisterKeyMappingsEvent event) -> event.register(OPEN));
        modBus.addListener((RegisterClientReloadListenersEvent event) ->
                event.registerReloadListener((ResourceManagerReloadListener) manager -> ClientState.resourcesReloaded()));
        NeoForge.EVENT_BUS.addListener((ClientTickEvent.Post event) -> {
            while (OPEN.consumeClick()) {
                if (Minecraft.getInstance().screen == null && Minecraft.getInstance().player != null) {
                    ClientState.requestOpen();
                }
            }
        });
        NeoForge.EVENT_BUS.addListener((ClientPlayerNetworkEvent.LoggingOut event) -> ClientState.reset());
    }
}
