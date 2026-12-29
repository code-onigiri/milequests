package dev.codeonigiri.milequests.progress;

import dev.codeonigiri.milequests.data.Maps;
import dev.codeonigiri.milequests.data.Quest;
import dev.codeonigiri.milequests.data.QuestBook;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** The rules of quest progression, shared by server and client. */
public final class QuestEngine {
    private QuestEngine() {
    }

    public static String key(Quest quest, Map<String, Object> entry) {
        return quest.id() + "/" + Maps.str(entry, "id");
    }

    public static long required(Map<String, Object> task) {
        return switch (Maps.str(task, "type")) {
            case "checkbox", "dimension", "location" -> 1;
            default -> Math.max(1, Maps.num(task, "count", 1));
        };
    }

    public static boolean isUnlocked(Progress progress, Quest quest) {
        return progress.completed.containsAll(quest.dependenciesView());
    }

    /** Whether tasks of this quest can currently advance. */
    public static boolean isActive(Progress progress, Quest quest) {
        return !progress.completed.contains(quest.id()) && isUnlocked(progress, quest);
    }

    public static long value(Progress progress, Quest quest, Map<String, Object> task) {
        return value(progress, key(quest, task), required(task));
    }

    public static long value(Progress progress, String key, long required) {
        return Math.min(required, progress.tasks.getOrDefault(key, 0L));
    }

    /** Raises a task to {@code value}; progress never goes backwards. */
    public static boolean raise(Progress progress, Quest quest, Map<String, Object> task, long value) {
        return raise(progress, key(quest, task), required(task), value);
    }

    public static boolean raise(Progress progress, String key, long required, long value) {
        long next = Math.min(required, value);
        if (next <= value(progress, key, required)) {
            return false;
        }
        progress.tasks.put(key, next);
        progress.evaluatedBook = null;
        return true;
    }

    public static List<Quest> completeIfNeeded(QuestBook book, Progress progress) {
        return progress.evaluatedBook == book.revision() ? List.of() : complete(book, progress);
    }

    /** Marks every quest whose tasks are done as completed and returns the newly completed ones. */
    public static List<Quest> complete(QuestBook book, Progress progress) {
        List<Quest> result = new ArrayList<>();
        boolean changed = true;
        while (changed) {
            changed = false;
            for (Quest quest : book.quests().values()) {
                if (isActive(progress, quest)
                        && quest.tasksView().stream().allMatch(task -> value(progress, quest, task) >= required(task))) {
                    progress.completed.add(quest.id());
                    result.add(quest);
                    changed = true;
                }
            }
        }
        progress.evaluatedBook = book.revision();
        return result;
    }

    public static Set<String> claimedRewards(QuestBook book, Progress progress, Set<String> personalClaims) {
        Set<String> claimed = new HashSet<>(personalClaims);
        if (!progress.teamClaimed.isEmpty()) {
            for (String key : book.teamRewardKeys()) {
                if (progress.teamClaimed.contains(key)) {
                    claimed.add(key);
                }
            }
        }
        return claimed;
    }

    public static boolean canClaim(Progress progress, Set<String> claimed, Quest quest, Map<String, Object> reward) {
        String key = key(quest, reward);
        return progress.completed.contains(quest.id()) && !claimed.contains(key)
                && !(Maps.bool(reward, "team") && progress.teamClaimed.contains(key));
    }
}
