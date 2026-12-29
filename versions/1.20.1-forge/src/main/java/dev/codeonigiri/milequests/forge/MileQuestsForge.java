package dev.codeonigiri.milequests.forge;

import dev.codeonigiri.milequests.GameObjects;
import dev.codeonigiri.milequests.MileQuests;
import dev.codeonigiri.milequests.server.ServerHooks;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.event.TagsUpdatedEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.event.server.ServerStartedEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.loading.FMLEnvironment;
import net.minecraftforge.fml.loading.FMLPaths;

@Mod(MileQuests.MOD_ID)
public final class MileQuestsForge {
    public MileQuestsForge() {
        MileQuests.init("Forge");
        ForgeNetwork.register();

        var events = MinecraftForge.EVENT_BUS;
        events.addListener((TagsUpdatedEvent event) -> GameObjects.clearCaches());
        events.addListener((ServerStartedEvent event) -> ServerHooks.start(
                event.getServer(), FMLPaths.CONFIGDIR.get(), ForgeNetwork::sendToPlayer));
        events.addListener((ServerStoppingEvent event) -> ServerHooks.stop());
        events.addListener((LevelEvent.Save event) -> ServerHooks.save());
        events.addListener((TickEvent.ServerTickEvent event) -> {
            if (event.phase == TickEvent.Phase.END) {
                ServerHooks.tick();
            }
        });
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
            ForgeClient.register();
        }
    }
}
