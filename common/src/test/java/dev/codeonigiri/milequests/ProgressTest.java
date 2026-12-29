package dev.codeonigiri.milequests;

import com.google.gson.Gson;
import dev.codeonigiri.milequests.data.Chapter;
import dev.codeonigiri.milequests.data.Quest;
import dev.codeonigiri.milequests.data.QuestBook;
import dev.codeonigiri.milequests.progress.Progress;
import dev.codeonigiri.milequests.progress.ProgressData;
import dev.codeonigiri.milequests.progress.QuestEngine;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ProgressTest {
    private final Map<String, Object> kills = Map.of("id", "k", "type", "kill", "count", 2L);
    private final Map<String, Object> reward = Map.of("id", "r", "type", "xp", "team", true);
    private final Quest first = Quest.of("a", "c", Map.of("tasks", List.of(kills), "rewards", List.of(reward)));
    private final Quest second = Quest.of("b", "c", Map.of("dependencies", List.of("a"),
            "tasks", List.of(Map.of("type", "checkbox"))));

    private QuestBook book() {
        return book(first);
    }

    private QuestBook book(Quest firstQuest) {
        Chapter chapter = new Chapter("c", Map.of());
        chapter.quests().put("a", firstQuest);
        chapter.quests().put("b", second);
        return new QuestBook(List.of(chapter));
    }

    @Test
    void dependenciesLockUntilTasksComplete() {
        QuestBook book = book();
        Progress progress = new Progress();
        assertFalse(QuestEngine.isActive(progress, second));
        assertTrue(QuestEngine.raise(progress, first, kills, 1));
        assertFalse(QuestEngine.raise(progress, first, kills, 0));
        assertEquals(List.of(), QuestEngine.complete(book, progress));
        QuestEngine.raise(progress, first, kills, 99);
        assertEquals(2, QuestEngine.value(progress, first, kills));
        assertEquals(List.of(first), QuestEngine.complete(book, progress));
        assertTrue(QuestEngine.isActive(progress, second));
    }

    @Test
    void completionSkipsStableProgressAndRunsAfterChangesAndReload() {
        QuestBook original = book();
        Progress progress = new Progress();
        assertEquals(List.of(), QuestEngine.completeIfNeeded(original, progress));
        List<Quest> skipped = QuestEngine.completeIfNeeded(original, progress);
        assertSame(skipped, QuestEngine.completeIfNeeded(original, progress));
        assertFalse(QuestEngine.raise(progress, first, kills, 0));
        assertSame(skipped, QuestEngine.completeIfNeeded(original, progress));
        assertTrue(QuestEngine.raise(progress, first, kills, 1));
        assertNotSame(skipped, QuestEngine.completeIfNeeded(original, progress));
        assertSame(skipped, QuestEngine.completeIfNeeded(original, progress));
        Quest taskless = Quest.of("a", "c", Map.of());
        QuestBook reloaded = book(taskless);
        assertEquals(List.of(taskless), QuestEngine.completeIfNeeded(reloaded, progress));
        assertEquals(List.of(taskless), QuestEngine.completeIfNeeded(reloaded, new Progress()));
    }

    @Test
    void joiningInvalidatesAStableTeamCompletionEvaluation() {
        ProgressData data = new ProgressData();
        ProgressData.Team team = data.create("red", "alice", "Alice");
        QuestBook book = book();
        QuestEngine.completeIfNeeded(book, team.progress);
        Progress joining = data.progressOf("bob");
        QuestEngine.raise(joining, first, kills, 2);
        data.invite("alice", "bob");
        assertSame(team, data.join("red", "bob", "Bob"));
        assertEquals(List.of(first), QuestEngine.completeIfNeeded(book, team.progress));
    }

    @Test
    void generatedEntryIdsFollowTheEntryWhenReordered() {
        Map<String, Object> oak = Map.of("type", "item", "item", "minecraft:oak_log", "count", 1L);
        Map<String, Object> stone = Map.of("type", "item", "item", "minecraft:stone");
        List<Map<String, Object>> before = Quest.of("q", "c", Map.of("tasks", List.of(oak, stone))).tasks();
        List<Map<String, Object>> after = Quest.of("q", "c", Map.of("tasks", List.of(stone, oak, oak))).tasks();
        assertEquals(before.get(0).get("id"), after.get(1).get("id"));
        assertEquals(before.get(1).get("id"), after.get(0).get("id"));
        assertNotEquals(after.get(1).get("id"), after.get(2).get("id"));
    }

    @Test
    void teamRewardIsClaimedOnce() {
        Progress progress = new Progress();
        Set<String> claimed = new HashSet<>();
        assertFalse(QuestEngine.canClaim(progress, claimed, first, reward));
        progress.completed.add("a");
        assertTrue(QuestEngine.canClaim(progress, claimed, first, reward));
        progress.teamClaimed.add("a/r");
        assertFalse(QuestEngine.canClaim(progress, claimed, first, reward));
    }

    @Test
    void rewardSnapshotUsesTheCurrentRewardScope() {
        Progress progress = new Progress();
        progress.completed.add("a");
        assertEquals(Set.of(), QuestEngine.claimedRewards(book(), progress, Set.of()));

        progress.teamClaimed.addAll(Set.of("a/r", "removed/r"));
        Set<String> bobClaims = Set.of("a/emerald");
        assertEquals(Set.of("a/r", "a/emerald"), QuestEngine.claimedRewards(book(), progress, bobClaims));

        Map<String, Object> personalReward = Map.of("id", "r", "type", "xp");
        Quest edited = Quest.of("a", "c", Map.of("rewards", List.of(personalReward)));
        QuestBook editedBook = book(edited);
        Set<String> bobSnapshot = QuestEngine.claimedRewards(editedBook, progress, bobClaims);
        assertEquals(bobClaims, bobSnapshot);
        assertTrue(QuestEngine.canClaim(progress, bobSnapshot, edited, personalReward));
        assertEquals(Set.of("a/r"), QuestEngine.claimedRewards(editedBook, progress, Set.of("a/r")));
        assertEquals(Set.of("a/r", "removed/r"), progress.teamClaimed);
    }

    @Test
    void teamsShareProgressAndMembersKeepItOnLeaving() {
        ProgressData data = new ProgressData();
        data.progressOf("alice").completed.add("a");
        data.progressOf("bob").tasks.put("b/t0", 1L);
        data.create("red", "alice", "Alice");
        assertThrows(IllegalStateException.class, () -> data.join("red", "bob", "Bob"));
        data.invite("alice", "bob");
        data.join("red", "bob", "Bob");
        assertTrue(data.progressOf("bob") == data.progressOf("alice"));
        assertTrue(data.progressOf("bob").completed.contains("a"));
        assertEquals(1L, data.progressOf("alice").tasks.get("b/t0"));

        data.leave("bob");
        assertTrue(data.progressOf("bob").completed.contains("a"));
        data.progressOf("alice").completed.add("later");
        assertFalse(data.progressOf("bob").completed.contains("later"));
        data.leave("alice");
        assertNull(data.teamOf("alice"));
        assertTrue(data.teams.isEmpty());
    }

    @Test
    void indexesUuidMembershipAfterLoadJoinAndLeaveWithoutChangingTheSave() {
        UUID alice = UUID.fromString("00000000-0000-0000-0000-000000000001");
        UUID bob = UUID.fromString("00000000-0000-0000-0000-000000000002");
        ProgressData original = new ProgressData();
        assertNull(original.teamOf(alice));
        assertSame(original.create("red", alice.toString(), "Alice"), original.teamOf(alice));
        original.invite(alice.toString(), bob.toString());
        Gson gson = new Gson();
        String json = gson.toJson(original);
        assertFalse(json.contains("teamsBy"));
        ProgressData loaded = gson.fromJson(json, ProgressData.class);
        loaded.rebuildTeamIndex();
        ProgressData.Team team = loaded.teamOf(alice);
        assertSame(loaded.teams.get("red"), team);
        assertNull(loaded.teamOf(bob));
        assertSame(team, loaded.join("red", bob.toString(), "Bob"));
        assertSame(team.progress, loaded.progressOf(bob));
        loaded.leave(alice.toString());
        assertNull(loaded.teamOf(alice));
        assertSame(team, loaded.teamOf(bob));
        loaded.leave(bob.toString());
        assertNull(loaded.teamOf(bob));
        assertTrue(loaded.teams.isEmpty());
    }
}
