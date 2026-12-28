package dev.codeonigiri.milequests.neoforge;

import dev.codeonigiri.milequests.MileQuests;
import dev.codeonigiri.milequests.client.ClientState;
import dev.codeonigiri.milequests.server.ServerHooks;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

final class NeoForgeNetwork {
    private record ToClient(byte[] data) implements CustomPacketPayload {
        static final Type<ToClient> TYPE = payloadType("to_client");
        static final StreamCodec<RegistryFriendlyByteBuf, ToClient> CODEC = StreamCodec.composite(
                ByteBufCodecs.BYTE_ARRAY, ToClient::data, ToClient::new);

        @Override
        public Type<ToClient> type() {
            return TYPE;
        }
    }

    private record ToServer(byte[] data) implements CustomPacketPayload {
        static final Type<ToServer> TYPE = payloadType("to_server");
        static final StreamCodec<RegistryFriendlyByteBuf, ToServer> CODEC = StreamCodec.composite(
                ByteBufCodecs.BYTE_ARRAY, ToServer::data, ToServer::new);

        @Override
        public Type<ToServer> type() {
            return TYPE;
        }
    }

    private NeoForgeNetwork() {
    }

    private static <T extends CustomPacketPayload> CustomPacketPayload.Type<T> payloadType(String path) {
        return new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath(MileQuests.MOD_ID, path));
    }

    static void register(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar("1");
        registrar.playToClient(ToClient.TYPE, ToClient.CODEC,
                (payload, context) -> ClientState.receive(payload.data));
        registrar.playToServer(ToServer.TYPE, ToServer.CODEC,
                (payload, context) -> ServerHooks.receive((ServerPlayer) context.player(), payload.data));
    }

    static void sendToPlayer(ServerPlayer player, byte[] data) {
        PacketDistributor.sendToPlayer(player, new ToClient(data));
    }

    static void sendToServer(byte[] data) {
        PacketDistributor.sendToServer(new ToServer(data));
    }
}
