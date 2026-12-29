package dev.codeonigiri.milequests.server;

import dev.codeonigiri.milequests.data.Maps;
import dev.codeonigiri.milequests.data.Quest;
import dev.codeonigiri.milequests.data.QuestBook;
import dev.codeonigiri.milequests.progress.QuestEngine;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.function.IntFunction;
import java.util.function.Predicate;
import java.util.function.ToLongFunction;

record AutomaticTasks<D>(Quest quest, List<Task<D>> tasks) {
    enum Kind { ITEM, STAT, DIMENSION, LOCATION }

    record Task<D>(String key, long required, Kind kind, String spec, D dimension,
            double x, double y, double z, double radiusSquared) {
    }

    static <D> List<AutomaticTasks<D>> index(QuestBook book, Function<String, D> dimensionId) {
        List<AutomaticTasks<D>> result = new ArrayList<>();
        Map<String, D> dimensions = new HashMap<>();
        for (Quest quest : book.quests().values()) {
            List<Task<D>> tasks = new ArrayList<>();
            for (Map<String, Object> task : quest.tasksView()) {
                Kind kind = switch (Maps.str(task, "type")) {
                    case "item" -> Maps.bool(task, "consume") ? null : Kind.ITEM;
                    case "stat" -> Kind.STAT;
                    case "dimension" -> Kind.DIMENSION;
                    case "location" -> Kind.LOCATION;
                    default -> null;
                };
                if (kind == null) {
                    continue;
                }
                String spec = switch (kind) {
                    case ITEM -> Maps.str(task, "item");
                    case STAT -> Maps.str(task, "stat");
                    default -> "";
                };
                D dimension = null;
                if (kind == Kind.DIMENSION || kind == Kind.LOCATION) {
                    String id = Maps.str(task, "dimension");
                    if (!dimensions.containsKey(id)) {
                        dimensions.put(id, dimensionId.apply(id));
                    }
                    dimension = dimensions.get(id);
                }
                double radius = kind == Kind.LOCATION ? Math.max(0, Maps.decimal(task, "radius", 1)) : 0;
                tasks.add(new Task<>(QuestEngine.key(quest, task), QuestEngine.required(task), kind, spec, dimension,
                        Maps.decimal(task, "x", 0) + 0.5, Maps.decimal(task, "y", 0),
                        Maps.decimal(task, "z", 0) + 0.5, radius * radius));
            }
            if (!tasks.isEmpty()) {
                result.add(new AutomaticTasks<>(quest, List.copyOf(tasks)));
            }
        }
        return List.copyOf(result);
    }

    static final class InventoryCounts<I> {
        private final Map<I, Long> items = new HashMap<>();
        private final Map<String, Long> specs = new HashMap<>();

        static <S, I> InventoryCounts<I> capture(int size, IntFunction<S> stackAt,
                Function<S, I> itemOf, ToLongFunction<S> countOf) {
            InventoryCounts<I> result = new InventoryCounts<>();
            for (int i = 0; i < size; i++) {
                S stack = stackAt.apply(i);
                I item = itemOf.apply(stack);
                if (item != null) {
                    result.items.merge(item, countOf.applyAsLong(stack), Long::sum);
                }
            }
            return result;
        }

        long count(String spec, ToLongFunction<String> resolve) {
            return specs.computeIfAbsent(spec, key -> resolve.applyAsLong(key));
        }

        long exact(I item) {
            return items.getOrDefault(item, 0L);
        }

        long matching(Predicate<I> matches) {
            long count = 0;
            for (var entry : items.entrySet()) {
                if (matches.test(entry.getKey())) {
                    count += entry.getValue();
                }
            }
            return count;
        }
    }
}
