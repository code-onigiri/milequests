package dev.codeonigiri.milequests;

import dev.codeonigiri.milequests.data.Chapter;
import dev.codeonigiri.milequests.data.Quest;
import dev.codeonigiri.milequests.data.QuestBook;
import dev.codeonigiri.milequests.progress.NextGuide;
import dev.codeonigiri.milequests.progress.NextGuide.Kind;
import dev.codeonigiri.milequests.progress.NextGuide.Suggestion;
import dev.codeonigiri.milequests.progress.Progress;
import dev.codeonigiri.milequests.progress.QuestEngine;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class NextGuideTest {
    private static final String LOGS = "#minecraft:logs";
    private static final Map<String, Object> CHECK = Map.of("id", "check", "type", "checkbox");
    private static final Map<String, Object> KILL = Map.of("id", "kill", "type", "kill", "count", 5L);
    private static final Map<String, Object> REWARD = Map.of("id", "reward", "type", "xp");

    @Test
    void ranksKindsAndExcludesLockedAndAlreadyClaimedQuests() {
        Quest available = quest("available", KILL);
        Quest partial = quest("partial", KILL, CHECK);
        Quest ready = quest("ready", CHECK);
        Quest reward = Quest.of("reward", "c", Map.of("rewards", List.of(REWARD)));
        Quest claimed = Quest.of("claimed", "c", Map.of("rewards", List.of(REWARD)));
        Quest team = Quest.of("team", "c",
                Map.of("rewards", List.of(Map.of("id", "reward", "type", "xp", "team", true))));
        Quest finished = quest("finished", CHECK);
        Quest locked = dependent("locked", "ready");
        Progress progress = new Progress();
        progress.completed.addAll(List.of("reward", "claimed", "team", "finished"));
        progress.teamClaimed.add("team/reward");

        List<Suggestion> result = NextGuide.suggest(book(available, partial, ready, reward, claimed, team, finished,
                locked), progress, Set.of("claimed/reward"), spec -> 0);
        assertEquals(List.of(reward, ready, partial, available), result.stream().map(Suggestion::quest).toList());
        assertEquals(List.of(Kind.CLAIM_REWARD, Kind.READY_NOW, Kind.MAKE_PROGRESS, Kind.AVAILABLE),
                result.stream().map(Suggestion::kind).toList());
        assertNull(result.get(0).focusTask());
        assertEquals(CHECK, result.get(2).focusTask());
        assertEquals(1, result.get(2).remaining());
        assertEquals(KILL, result.get(3).focusTask());
    }

    @Test
    void submittedItemsAddToProgressButCollectedItemsDoNot() {
        Map<String, Object> submit = item(true);
        Map<String, Object> collect = item(false);
        Quest submitting = quest("submitting", submit, CHECK);
        Quest collecting = quest("collecting", collect);
        Progress progress = new Progress();
        QuestEngine.raise(progress, submitting, submit, 3);
        QuestEngine.raise(progress, collecting, collect, 3);

        List<Suggestion> result = NextGuide.suggest(book(submitting, collecting), progress, Set.of(),
                spec -> LOGS.equals(spec) ? 4 : 0);
        assertEquals(List.of(Kind.READY_NOW, Kind.MAKE_PROGRESS), result.stream().map(Suggestion::kind).toList());
        assertEquals(submit, result.get(0).focusTask());
        assertEquals(collect, result.get(1).focusTask());
        for (Suggestion suggestion : result) {
            assertEquals(4, suggestion.inInventory());
            assertEquals(4, suggestion.remaining());
        }

        result = NextGuide.suggest(book(submitting, collecting), progress, Set.of(), spec -> 7, spec -> 0);
        assertEquals(collecting, result.get(0).quest());
        assertEquals(Kind.READY_NOW, result.get(0).kind());
        assertEquals(Kind.MAKE_PROGRESS, result.get(1).kind());
        assertEquals(CHECK, result.get(1).focusTask());
    }

    @Test
    void submissionTasksWithTheSameSpecShareTheInventory() {
        String logs = "minecraft:oak_log";
        Map<String, Object> first = Map.of("id", "first", "type", "item", "item", logs, "consume", true, "count", 4L);
        Map<String, Object> second = Map.of("id", "second", "type", "item", "item", logs, "consume", true, "count", 4L);
        Quest submitLogs = quest("submitLogs", first, second);
        QuestBook book = book(submitLogs);
        Progress progress = new Progress();

        Suggestion partial = NextGuide.suggest(book, progress, Set.of(), spec -> logs.equals(spec) ? 4 : 0).get(0);
        assertEquals(Kind.MAKE_PROGRESS, partial.kind());
        assertEquals(4, partial.inInventory());
        assertEquals(Kind.READY_NOW,
                NextGuide.suggest(book, progress, Set.of(), spec -> logs.equals(spec) ? 8 : 0).get(0).kind());

        QuestEngine.raise(progress, submitLogs, first, 3);
        assertEquals(Kind.READY_NOW,
                NextGuide.suggest(book, progress, Set.of(), spec -> logs.equals(spec) ? 5 : 0).get(0).kind());
    }

    @Test
    void prefersInventoryMatchesThenHigherTaskCompletion() {
        Map<String, Object> collect = item(false);
        Quest unchanged = quest("unchanged", collect, KILL, CHECK);
        Quest ratioLow = quest("ratioLow", collect, KILL);
        Quest ratioHigh = quest("ratioHigh", collect, KILL, CHECK);
        Quest equal = quest("equal", collect, KILL, CHECK);
        Progress progress = new Progress();
        QuestEngine.raise(progress, unchanged, collect, 3);
        QuestEngine.raise(progress, unchanged, CHECK, 1);
        QuestEngine.raise(progress, unchanged, KILL, QuestEngine.required(KILL));
        QuestEngine.raise(progress, ratioHigh, CHECK, 1);
        QuestEngine.raise(progress, equal, CHECK, 1);

        List<Suggestion> result = NextGuide.suggest(book(unchanged, ratioLow, ratioHigh, equal), progress, Set.of(),
                spec -> 3);
        assertEquals(List.of(ratioHigh, equal, ratioLow, unchanged), result.stream().map(Suggestion::quest).toList());
        assertEquals(collect, result.get(0).focusTask());
        assertEquals(1, result.get(0).doneTasks());
        assertEquals(3, result.get(0).totalTasks());
        assertEquals(Kind.MAKE_PROGRESS, result.get(3).kind());
        assertEquals(2, result.get(3).doneTasks());
    }

    @Test
    void availableQuestsRankByDistinctDependentsThenBookOrder() {
        Quest low = quest("low", KILL);
        Quest high = quest("high", KILL);
        Quest tie = quest("tie", KILL);
        List<Suggestion> result = NextGuide.suggest(book(low, high, tie, dependent("one", "high", "low"),
                dependent("two", "high", "tie", "tie")), new Progress(), Set.of(),
                spec -> { throw new AssertionError("Non-item tasks do not query the inventory"); });
        assertEquals(List.of(high, low, tie), result.stream().map(Suggestion::quest).toList());
        assertEquals(List.of(2, 1, 1), result.stream().map(Suggestion::unlocksCount).toList());
    }

    @Test
    void handlesEmptyBooksAndActiveQuestsWithNoRemainingTasks() {
        Progress progress = new Progress();
        assertEquals(List.of(), NextGuide.suggest(new QuestBook(), progress, Set.of(), spec -> 0));
        Quest empty = Quest.of("empty", "c", Map.of());
        Quest done = quest("done", CHECK);
        QuestEngine.raise(progress, done, CHECK, 1);
        List<Suggestion> result = NextGuide.suggest(book(empty, done), progress, Set.of(), spec -> 0);
        assertEquals(List.of(Kind.READY_NOW, Kind.READY_NOW), result.stream().map(Suggestion::kind).toList());
        assertEquals(List.of(0, 1), result.stream().map(Suggestion::doneTasks).toList());
        result.forEach(suggestion -> assertNull(suggestion.focusTask()));
    }

    private static Map<String, Object> item(boolean consume) {
        return Map.of("id", "logs", "type", "item", "item", LOGS, "consume", consume, "count", 7L);
    }

    @SafeVarargs
    private static Quest quest(String id, Map<String, Object>... tasks) {
        return Quest.of(id, "c", Map.of("tasks", List.of(tasks)));
    }

    private static Quest dependent(String id, String... dependencies) {
        return Quest.of(id, "c", Map.of("dependencies", List.of(dependencies), "tasks", List.of(CHECK)));
    }

    private static QuestBook book(Quest... quests) {
        Chapter chapter = new Chapter("c", Map.of());
        for (Quest quest : quests) {
            chapter.quests().put(quest.id(), quest);
        }
        return new QuestBook(List.of(chapter));
    }
}
