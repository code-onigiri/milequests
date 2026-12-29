package dev.codeonigiri.milequests.client;

import java.util.Locale;
import java.util.function.Predicate;

final class PickerSearch {
    private PickerSearch() {
    }

    static String index(String id, String name) {
        return (id + " " + name).toLowerCase(Locale.ROOT).replace('_', ' ');
    }

    static Predicate<String> matching(String query) {
        String[] terms = query.strip().toLowerCase(Locale.ROOT).replace('_', ' ').split("\\s+");
        return index -> {
            for (String term : terms) {
                if (!index.contains(term)) {
                    return false;
                }
            }
            return true;
        };
    }

    static boolean isVisibleResult(int selected, int first, int rows) {
        return selected >= first && selected < first + rows;
    }
}
