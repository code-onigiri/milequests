package dev.codeonigiri.milequests.progress;

import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Everything saved per world. Players and teams are identified by strings so it maps to JSON. */
public final class ProgressData {
    public static final class Team {
        public String name;
        /** Player id to player name. */
        public Map<String, String> members = new LinkedHashMap<>();
        public Set<String> invited = new LinkedHashSet<>();
        public Progress progress = new Progress();
    }

    public Map<String, Team> teams = new LinkedHashMap<>();
    public Map<String, Progress> solo = new HashMap<>();
    /** Player id to the reward keys that player has claimed, kept when changing teams. */
    public Map<String, Set<String>> claimed = new HashMap<>();
    private transient Map<UUID, Team> teamsByPlayer;
    private transient Map<String, Team> teamsByOtherId;

    public Team teamOf(String player) {
        UUID uuid = canonicalUuid(player);
        return uuid == null ? otherTeams().get(player) : teamOf(uuid);
    }

    public Team teamOf(UUID player) {
        if (teamsByPlayer == null) {
            rebuildTeamIndex();
        }
        return teamsByPlayer.get(player);
    }

    public void rebuildTeamIndex() {
        teamsByPlayer = new HashMap<>();
        teamsByOtherId = new HashMap<>();
        for (Team team : teams.values()) {
            for (String player : team.members.keySet()) {
                indexMember(player, team);
            }
        }
    }

    private Map<String, Team> otherTeams() {
        if (teamsByOtherId == null) {
            rebuildTeamIndex();
        }
        return teamsByOtherId;
    }

    private void indexMember(String player, Team team) {
        UUID uuid = canonicalUuid(player);
        if (uuid == null) {
            teamsByOtherId.putIfAbsent(player, team);
        } else {
            teamsByPlayer.putIfAbsent(uuid, team);
        }
    }

    private static UUID canonicalUuid(String player) {
        if (player == null || player.length() != 36) {
            return null;
        }
        try {
            UUID uuid = UUID.fromString(player);
            return uuid.toString().equals(player) ? uuid : null;
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    public Progress progressOf(String player) {
        Team team = teamOf(player);
        return team != null ? team.progress : solo.computeIfAbsent(player, key -> new Progress());
    }

    public Progress progressOf(UUID player) {
        Team team = teamOf(player);
        return team != null ? team.progress : solo.computeIfAbsent(player.toString(), key -> new Progress());
    }

    public Set<String> claimedBy(String player) {
        return claimed.computeIfAbsent(player, key -> new HashSet<>());
    }

    public Team create(String name, String player, String playerName) {
        if (teams.containsKey(name)) {
            throw new IllegalStateException("A team with that name already exists");
        }
        if (teamOf(player) != null) {
            throw new IllegalStateException("Leave your current team first");
        }
        Team team = new Team();
        team.name = name;
        team.progress.merge(progressOf(player));
        team.members.put(player, playerName);
        teams.put(name, team);
        indexMember(player, team);
        return team;
    }

    public void invite(String inviter, String invited) {
        Team team = teamOf(inviter);
        if (team == null) {
            throw new IllegalStateException("You are not in a team");
        }
        team.invited.add(invited);
    }

    /** Joining pools the player's own progress with the team's. */
    public Team join(String name, String player, String playerName) {
        Team team = teams.get(name);
        if (team == null || !team.invited.contains(player)) {
            throw new IllegalStateException("You have no invitation to that team");
        }
        if (teamOf(player) != null) {
            throw new IllegalStateException("Leave your current team first");
        }
        team.progress.merge(progressOf(player));
        team.invited.remove(player);
        team.members.put(player, playerName);
        indexMember(player, team);
        return team;
    }

    /** A leaving player keeps a copy of what the team had done. */
    public Team leave(String player) {
        Team team = teamOf(player);
        if (team == null) {
            throw new IllegalStateException("You are not in a team");
        }
        Progress own = new Progress();
        own.merge(team.progress);
        solo.put(player, own);
        team.members.remove(player);
        if (team.members.isEmpty()) {
            teams.remove(team.name);
        }
        rebuildTeamIndex();
        return team;
    }
}
