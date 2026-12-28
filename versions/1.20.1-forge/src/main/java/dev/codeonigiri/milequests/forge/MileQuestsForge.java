package dev.codeonigiri.milequests.forge;

import dev.codeonigiri.milequests.MileQuests;
import net.minecraftforge.fml.common.Mod;

@Mod(MileQuests.MOD_ID)
public final class MileQuestsForge {
    public MileQuestsForge() {
        MileQuests.init("Forge");
    }
}
