package dev.codeonigiri.milequests.neoforge;

import dev.codeonigiri.milequests.MileQuests;
import net.neoforged.fml.common.Mod;

@Mod(MileQuests.MOD_ID)
public final class MileQuestsNeoForge {
    public MileQuestsNeoForge() {
        MileQuests.init("NeoForge");
    }
}
