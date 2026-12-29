package dev.codeonigiri.milequests.data;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Every chapter and quest, indexed by id. Quest ids are unique across chapters. */
public final class QuestBook {
    private static final Comparator<Chapter> CHAPTER_ORDER =
            Comparator.comparingLong(Chapter::order).thenComparing(Chapter::id);

    public record ChapterEntry(Chapter chapter, int depth, boolean hasChildren) {
    }

    private final Map<String, Chapter> chapters = new LinkedHashMap<>();
    private final Map<String, Quest> quests = new LinkedHashMap<>();
    private final Map<String, Map<String, String>> translations = new LinkedHashMap<>();
    private final Map<String, Integer> dependentCounts = new HashMap<>();
    private final Set<String> teamRewardKeys;
    private final Object revision = new Object();

    public QuestBook() {
        this(List.of());
    }

    public QuestBook(List<Chapter> source) {
        this(source, Map.of());
    }

    QuestBook(List<Chapter> source, Map<String, Map<String, String>> locales) {
        locales.forEach((locale, values) -> translations.put(locale, Map.copyOf(values)));
        source.stream()
                .sorted(CHAPTER_ORDER)
                .forEach(chapter -> {
                    chapters.put(chapter.id(), chapter);
                    quests.putAll(chapter.quests());
                });
        Set<String> teamRewards = new LinkedHashSet<>();
        Set<String> seen = new HashSet<>();
        for (Quest quest : quests.values()) {
            for (String dependency : quest.dependenciesView()) {
                if (seen.add(dependency)) {
                    dependentCounts.merge(dependency, 1, Integer::sum);
                }
            }
            seen.clear();
            for (Map<String, Object> reward : quest.rewardsView()) {
                if (Maps.bool(reward, "team")) {
                    teamRewards.add(quest.id() + "/" + Maps.str(reward, "id"));
                }
            }
        }
        teamRewardKeys = Collections.unmodifiableSet(teamRewards);
    }

    public Map<String, Chapter> chapters() {
        return chapters;
    }

    public boolean createsChapterCycle(String chapterId, String parentId) {
        Set<String> seen = new HashSet<>();
        while (!parentId.isEmpty() && seen.add(parentId)) {
            if (parentId.equals(chapterId)) {
                return true;
            }
            Chapter parent = chapters.get(parentId);
            parentId = parent == null ? "" : parent.parent();
        }
        return false;
    }

    public List<ChapterEntry> chapterTree(Set<String> collapsed) {
        Set<String> cyclic = cyclicChapters();
        Map<String, List<Chapter>> children = new HashMap<>();
        chapters.values().stream().sorted(CHAPTER_ORDER).forEach(chapter -> {
            String parent = chapter.parent();
            if (cyclic.contains(chapter.id()) || !chapters.containsKey(parent)) {
                parent = "";
            }
            children.computeIfAbsent(parent, key -> new ArrayList<>()).add(chapter);
        });
        List<ChapterEntry> entries = new ArrayList<>();
        Deque<ChapterEntry> pending = new ArrayDeque<>();
        pushChapters(pending, children, "", 0);
        while (!pending.isEmpty()) {
            ChapterEntry entry = pending.pop();
            entries.add(entry);
            String id = entry.chapter().id();
            if (!collapsed.contains(id)) {
                pushChapters(pending, children, id, entry.depth() + 1);
            }
        }
        return entries;
    }

    private Set<String> cyclicChapters() {
        Set<String> cyclic = new HashSet<>();
        Set<String> visited = new HashSet<>();
        for (Chapter chapter : chapters.values()) {
            Set<String> path = new HashSet<>();
            Chapter next = chapter;
            while (next != null && !visited.contains(next.id())) {
                if (!path.add(next.id())) {
                    Chapter start = next;
                    do {
                        cyclic.add(next.id());
                        next = chapters.get(next.parent());
                    } while (next != start);
                    break;
                }
                next = next.parent().isEmpty() ? null : chapters.get(next.parent());
            }
            visited.addAll(path);
        }
        return cyclic;
    }

    private static void pushChapters(Deque<ChapterEntry> pending, Map<String, List<Chapter>> children, String parent,
            int depth) {
        List<Chapter> siblings = children.getOrDefault(parent, List.of());
        for (int i = siblings.size() - 1; i >= 0; i--) {
            Chapter chapter = siblings.get(i);
            pending.push(new ChapterEntry(chapter, depth, children.containsKey(chapter.id())));
        }
    }

    public Map<String, Quest> quests() {
        return quests;
    }

    public Object revision() {
        return revision;
    }

    public int dependentCount(String quest) {
        return dependentCounts.getOrDefault(quest, 0);
    }

    public Set<String> teamRewardKeys() {
        return teamRewardKeys;
    }

    public Map<String, String> translations(String locale) {
        return translations.getOrDefault(locale, Map.of());
    }

    public String text(String locale, String key, String fallback) {
        String local = translations(locale).getOrDefault(key, "");
        if (!local.isEmpty()) {
            return local;
        }
        String english = translations(Translations.DEFAULT_LOCALE).getOrDefault(key, "");
        return english.isEmpty() ? fallback : english;
    }

    /** Whether giving {@code quest} these dependencies would make it depend on itself. */
    public boolean createsCycle(String quest, List<String> dependencies) {
        Deque<String> open = new ArrayDeque<>(dependencies);
        Set<String> seen = new HashSet<>();
        while (!open.isEmpty()) {
            String next = open.pop();
            if (next.equals(quest)) {
                return true;
            }
            Quest dependency = quests.get(next);
            if (dependency != null && seen.add(next)) {
                open.addAll(dependency.dependenciesView());
            }
        }
        return false;
    }

    /** The form sent to clients. */
    public Map<String, Object> toMap() {
        List<Object> list = new ArrayList<>();
        for (Chapter chapter : chapters.values()) {
            Map<String, Object> map = Maps.copy(chapter.data());
            map.put("id", chapter.id());
            List<Object> questList = new ArrayList<>();
            for (Quest quest : chapter.quests().values()) {
                Map<String, Object> questMap = Maps.copy(quest.data());
                questMap.put("id", quest.id());
                questList.add(questMap);
            }
            map.put("quests", questList);
            list.add(map);
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("chapters", list);
        result.put("translations", Maps.copy(translations));
        return result;
    }

    public static QuestBook fromMap(Map<String, Object> source) {
        List<Chapter> chapters = new ArrayList<>();
        for (Map<String, Object> map : Maps.maps(source, "chapters")) {
            String id = Maps.str(map, "id");
            List<Map<String, Object>> quests = Maps.maps(map, "quests");
            map.remove("id");
            map.remove("quests");
            Chapter chapter = new Chapter(id, map);
            for (Map<String, Object> quest : quests) {
                String questId = Maps.str(quest, "id");
                chapter.quests().put(questId, Quest.of(questId, id, quest));
            }
            chapters.add(chapter);
        }
        Map<String, Map<String, String>> locales = new LinkedHashMap<>();
        if (source.get("translations") instanceof Map<?, ?> values) {
            values.forEach((locale, entries) -> {
                if (locale instanceof String code && Ids.isValid(code) && entries instanceof Map<?, ?> map) {
                    locales.put(code, Translations.strings(map));
                }
            });
        }
        return new QuestBook(chapters, locales);
    }
}
