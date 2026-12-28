package dev.codeonigiri.milequests.data;

import java.util.concurrent.ThreadLocalRandom;
import java.util.regex.Pattern;

public final class Ids {
    /** Ids double as file names, so nothing that could leave the quest directory is accepted. */
    private static final Pattern VALID = Pattern.compile("[a-z0-9_-]{1,64}");

    private Ids() {
    }

    public static boolean isValid(String id) {
        return id != null && VALID.matcher(id).matches() && !id.equals("chapter");
    }

    /** Random, so that quests added on different branches do not collide when merged. */
    public static String random() {
        return String.format("%08x", ThreadLocalRandom.current().nextInt());
    }
}
