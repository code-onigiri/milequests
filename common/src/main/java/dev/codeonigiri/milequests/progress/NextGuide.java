package dev.codeonigiri.milequests.progress;

import dev.codeonigiri.milequests.data.Maps;
import dev.codeonigiri.milequests.data.Quest;
import dev.codeonigiri.milequests.data.QuestBook;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.ToLongFunction;

public final class NextGuide {
    private NextGuide() {
    }

    public enum Kind { CLAIM_REWARD, READY_NOW, MAKE_PROGRESS, AVAILABLE }

    public record Suggestion(Quest quest, Kind kind, int doneTasks, int totalTasks, Map<String, Object> focusTask,
            long inInventory, long remaining, int unlocksCount) {
    }

    public static List<Suggestion> suggest(QuestBook book, Progress progress, Set<String> claimed,
            ToLongFunction<String> inventoryCount) {
        return suggest(book, progress, claimed, inventoryCount, inventoryCount);
    }

    public static List<Suggestion> suggest(QuestBook book, Progress progress, Set<String> claimed,
            ToLongFunction<String> inventoryCount, ToLongFunction<String> submitCount) {
        Map<String, Integer> dependents = new HashMap<>();
        for (Quest quest : book.quests().values()) {
            for (String dependency : new HashSet<>(quest.dependenciesView())) {
                dependents.merge(dependency, 1, Integer::sum);
            }
        }
        List<Suggestion> suggestions = new ArrayList<>();
        for (Quest quest : book.quests().values()) {
            int unlocks = dependents.getOrDefault(quest.id(), 0);
            if (progress.completed.contains(quest.id())) {
                if (quest.rewardsView().stream().anyMatch(reward -> QuestEngine.canClaim(progress, claimed, quest, reward))) {
                    int tasks = quest.tasksView().size();
                    suggestions.add(new Suggestion(quest, Kind.CLAIM_REWARD, tasks, tasks, null, 0, 0, unlocks));
                }
            } else if (QuestEngine.isActive(progress, quest)) {
                suggestions.add(active(quest, progress, inventoryCount, submitCount, unlocks));
            }
        }
        suggestions.sort(Comparator.comparing(Suggestion::kind)
                .thenComparingInt(suggestion -> suggestion.kind() == Kind.MAKE_PROGRESS && hasItems(suggestion) ? 0 : 1)
                .thenComparingDouble(suggestion -> suggestion.kind() == Kind.MAKE_PROGRESS
                        ? -(double) suggestion.doneTasks() / suggestion.totalTasks() : 0)
                .thenComparingInt(suggestion -> suggestion.kind() == Kind.AVAILABLE ? -suggestion.unlocksCount() : 0));
        return suggestions;
    }

    private static Suggestion active(Quest quest, Progress progress, ToLongFunction<String> inventoryCount,
            ToLongFunction<String> submitCount, int unlocks) {
        List<Map<String, Object>> tasks = quest.tasksView();
        Map<String, Long> remainingToSubmit = new HashMap<>();
        int done = 0;
        boolean ready = true;
        boolean actionable = false;
        Map<String, Object> focus = null;
        int focusRank = Integer.MAX_VALUE;
        long inInventory = 0;
        long remaining = 0;
        for (Map<String, Object> task : tasks) {
            long required = QuestEngine.required(task);
            long value = QuestEngine.value(progress, quest, task);
            if (value >= required) {
                done++;
                continue;
            }
            String type = Maps.str(task, "type");
            boolean item = type.equals("item");
            boolean consume = item && Maps.bool(task, "consume");
            boolean checkbox = type.equals("checkbox");
            String spec = Maps.str(task, "item");
            long count = item ? (consume ? submitCount : inventoryCount).applyAsLong(spec) : 0;
            long missing = required - value;
            boolean hasItems = item && count > (consume ? 0 : value);
            if (consume) {
                long available = remainingToSubmit.getOrDefault(spec, count);
                ready &= available >= missing;
                remainingToSubmit.put(spec, Math.max(0, available - missing));
            } else {
                ready &= checkbox || (item && count >= required);
            }
            actionable |= hasItems || checkbox || value > 0;
            int rank = hasItems ? 0 : checkbox ? 1 : value > 0 ? 2 : 3;
            if (rank < focusRank) {
                focus = task;
                focusRank = rank;
                inInventory = count;
                remaining = missing;
            }
        }
        Kind kind = ready ? Kind.READY_NOW : actionable || done > 0 ? Kind.MAKE_PROGRESS : Kind.AVAILABLE;
        return new Suggestion(quest, kind, done, tasks.size(), focus, inInventory, remaining, unlocks);
    }

    private static boolean hasItems(Suggestion suggestion) {
        Map<String, Object> task = suggestion.focusTask();
        return Maps.str(task, "type").equals("item")
                && suggestion.inInventory() > (Maps.bool(task, "consume")
                        ? 0 : QuestEngine.required(task) - suggestion.remaining());
    }
}
