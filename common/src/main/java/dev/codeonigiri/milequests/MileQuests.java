package dev.codeonigiri.milequests;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Loader-independent entry point, called by each loader's {@code @Mod} class. */
public final class MileQuests {
    public static final String MOD_ID = "milequests";
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

    private MileQuests() {
    }

    public static void init(String loader) {
        LOGGER.info("MileQuests initialized on {}", loader);
    }
}
