package dev.codeonigiri.milequests.neoforge;

import dev.codeonigiri.milequests.GameObjects;
import dev.codeonigiri.milequests.MileQuests;
import dev.codeonigiri.milequests.server.ServerHooks;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.TagsUpdatedEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

@Mod(MileQuests.MOD_ID)
public final class MileQuestsNeoForge {
    public MileQuestsNeoForge(IEventBus modBus) {
        MileQuests.init("NeoForge");
        modBus.addListener(NeoForgeNetwork::register);

        IEventBus events = NeoForge.EVENT_BUS;
        events.addListener((TagsUpdatedEvent event) -> GameObjects.clearCaches());
        events.addListener((ServerStartedEvent event) -> ServerHooks.start(
                event.getServer(), FMLPaths.CONFIGDIR.get(), NeoForgeNetwork::sendToPlayer));
        events.addListener((ServerStoppingEvent event) -> ServerHooks.stop());
        events.addListener((LevelEvent.Save event) -> ServerHooks.save());
        events.addListener((ServerTickEvent.Post event) -> ServerHooks.tick());
        events.addListener((PlayerEvent.PlayerLoggedInEvent event) -> {
            if (event.getEntity() instanceof ServerPlayer player) {
                ServerHooks.join(player);
            }
        });
        events.addListener((PlayerEvent.PlayerLoggedOutEvent event) -> {
            if (event.getEntity() instanceof ServerPlayer player) {
                ServerHooks.logout(player);
            }
        });
        events.addListener(EventPriority.LOWEST, (LivingDeathEvent event) ->
                ServerHooks.death(event.getEntity(), event.getSource().getEntity()));
        events.addListener((RegisterCommandsEvent event) -> ServerHooks.registerCommands(event.getDispatcher()));

        if (FMLEnvironment.dist == Dist.CLIENT) {
            NeoForgeClient.register(modBus);
        }
    }
}
