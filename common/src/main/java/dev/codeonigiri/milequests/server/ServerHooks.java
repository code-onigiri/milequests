package dev.codeonigiri.milequests.server;

import com.mojang.brigadier.CommandDispatcher;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;

import java.nio.file.Path;
import java.util.function.BiConsumer;

/** What each loader's server events call. */
public final class ServerHooks {
    private static QuestServer current;

    private ServerHooks() {
    }

    public static void start(MinecraftServer server, Path configDir, BiConsumer<ServerPlayer, byte[]> sender) {
        current = new QuestServer(server, configDir, sender);
    }

    public static void stop() {
        if (current != null) {
            current.stop();
            current = null;
        }
    }

    public static void save() {
        if (current != null) {
            current.save();
        }
    }

    public static void tick() {
        if (current != null) {
            current.tick();
        }
    }

    public static void join(ServerPlayer player) {
        if (current != null) {
            current.join(player);
        }
    }

    public static void logout(ServerPlayer player) {
        if (current != null) {
            current.logout(player);
        }
    }

    public static void death(LivingEntity victim, Entity killer) {
        if (current != null && killer instanceof ServerPlayer player) {
            current.kill(player, victim);
        }
    }

    public static void receive(ServerPlayer player, byte[] chunk) {
        if (current != null) {
            current.receive(player, chunk);
        }
    }

    public static void registerCommands(CommandDispatcher<CommandSourceStack> dispatcher) {
        QuestServer.registerCommands(dispatcher, () -> current);
    }
}
