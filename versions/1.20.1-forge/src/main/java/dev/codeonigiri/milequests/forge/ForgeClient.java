package dev.codeonigiri.milequests.forge;

import com.mojang.blaze3d.platform.InputConstants;
import dev.codeonigiri.milequests.client.ClientState;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.RegisterClientReloadListenersEvent;
import net.minecraftforge.client.event.RegisterKeyMappingsEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import org.lwjgl.glfw.GLFW;

final class ForgeClient {
    private static final KeyMapping OPEN = new KeyMapping(
            "key.milequests.open", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_J, "key.categories.milequests");

    private ForgeClient() {
    }

    static void register() {
        ClientState.init(ForgeNetwork::sendToServer,
                view -> Minecraft.getInstance().setScreen(new ViewScreen(view)));
        var modBus = FMLJavaModLoadingContext.get().getModEventBus();
        modBus.addListener((RegisterKeyMappingsEvent event) -> event.register(OPEN));
        modBus.addListener((RegisterClientReloadListenersEvent event) ->
                event.registerReloadListener((ResourceManagerReloadListener) manager -> ClientState.resourcesReloaded()));
        MinecraftForge.EVENT_BUS.addListener((TickEvent.ClientTickEvent event) -> {
            while (event.phase == TickEvent.Phase.END && OPEN.consumeClick()) {
                if (Minecraft.getInstance().screen == null && Minecraft.getInstance().player != null) {
                    ClientState.requestOpen();
                }
            }
        });
        MinecraftForge.EVENT_BUS.addListener((ClientPlayerNetworkEvent.LoggingOut event) -> ClientState.reset());
    }
}
