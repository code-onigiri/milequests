package dev.codeonigiri.milequests.forge;

import dev.codeonigiri.milequests.MileQuests;
import dev.codeonigiri.milequests.client.ClientState;
import dev.codeonigiri.milequests.server.ServerHooks;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.network.simple.SimpleChannel;

import java.util.Optional;

final class ForgeNetwork {
    private static final String VERSION = "1";
    private static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(
            new ResourceLocation(MileQuests.MOD_ID, "main"), () -> VERSION, VERSION::equals, VERSION::equals);

    private record ToClient(byte[] data) {
    }

    private record ToServer(byte[] data) {
    }

    private ForgeNetwork() {
    }

    static void register() {
        CHANNEL.registerMessage(0, ToClient.class,
                (message, buffer) -> buffer.writeByteArray(message.data),
                buffer -> new ToClient(buffer.readByteArray()),
                (message, context) -> {
                    context.get().enqueueWork(() -> ClientState.receive(message.data));
                    context.get().setPacketHandled(true);
                },
                Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(1, ToServer.class,
                (message, buffer) -> buffer.writeByteArray(message.data),
                buffer -> new ToServer(buffer.readByteArray()),
                (message, context) -> {
                    ServerPlayer sender = context.get().getSender();
                    context.get().enqueueWork(() -> ServerHooks.receive(sender, message.data));
                    context.get().setPacketHandled(true);
                },
                Optional.of(NetworkDirection.PLAY_TO_SERVER));
    }

    static void sendToPlayer(ServerPlayer player, byte[] data) {
        CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), new ToClient(data));
    }

    static void sendToServer(byte[] data) {
        CHANNEL.sendToServer(new ToServer(data));
    }
}
