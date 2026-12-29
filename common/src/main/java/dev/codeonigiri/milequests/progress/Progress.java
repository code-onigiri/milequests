package dev.codeonigiri.milequests.progress;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/** What one player, or one team together, has done. */
public final class Progress {
    /** Keyed by {@code quest/task}. */
    public Map<String, Long> tasks = new HashMap<>();
    public Set<String> completed = new HashSet<>();
    /** Keys of rewards that only one member of a team may claim. */
    public Set<String> teamClaimed = new HashSet<>();
    transient Object evaluatedBook;

    public void merge(Progress other) {
        other.tasks.forEach((key, value) -> tasks.merge(key, value, Math::max));
        completed.addAll(other.completed);
        teamClaimed.addAll(other.teamClaimed);
        evaluatedBook = null;
    }
}
