package dev.codeonigiri.milequests.data;

import com.electronwill.nightconfig.core.UnmodifiableConfig;
import com.electronwill.nightconfig.toml.TomlParser;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * TOML reading, and writing in one canonical layout so that saving a file only changes the lines
 * that were edited: fixed key order, one value or array element per line, trailing commas.
 */
public final class Toml {
    private static final List<String> FIRST_KEYS = List.of(
            "id", "type", "title", "subtitle", "icon", "order", "x", "y", "shape", "size",
            "dependencies", "description");
    private static final Comparator<String> KEY_ORDER = Comparator
            .<String>comparingInt(key -> {
                int index = FIRST_KEYS.indexOf(key);
                return index < 0 ? FIRST_KEYS.size() : index;
            })
            .thenComparing(Comparator.naturalOrder());

    private Toml() {
    }

    public static Map<String, Object> parse(String text) {
        return fromConfig(new TomlParser().parse(text));
    }

    private static Map<String, Object> fromConfig(UnmodifiableConfig config) {
        Map<String, Object> result = new LinkedHashMap<>();
        config.valueMap().keySet().stream().sorted(KEY_ORDER)
                .forEach(key -> result.put(key, fromValue(config.valueMap().get(key))));
        return result;
    }

    private static Object fromValue(Object value) {
        if (value instanceof UnmodifiableConfig config) {
            return fromConfig(config);
        }
        if (value instanceof List<?> list) {
            List<Object> result = new ArrayList<>();
            list.forEach(element -> result.add(fromValue(element)));
            return result;
        }
        if (value instanceof Integer i) {
            return i.longValue();
        }
        // Dates, inf and nan cannot be sent to clients.
        if (value instanceof String || value instanceof Long || value instanceof Boolean
                || value instanceof Double d && Double.isFinite(d)) {
            return value;
        }
        throw new IllegalArgumentException("Unsupported value: " + value);
    }

    public static String write(Map<String, Object> map) {
        StringBuilder out = new StringBuilder();
        table(out, "", map);
        return out.toString();
    }

    private static void table(StringBuilder out, String path, Map<?, ?> map) {
        List<String> keys = map.keySet().stream().map(String::valueOf).sorted(KEY_ORDER).toList();
        for (String key : keys) {
            Object value = map.get(key);
            if (value == null || value instanceof Map<?, ?> || isTableArray(value)) {
                continue;
            }
            out.append(key(key)).append(" = ");
            if (value instanceof List<?> list && !list.isEmpty()) {
                out.append("[\n");
                list.forEach(element -> {
                    out.append("    ");
                    inline(out, element);
                    out.append(",\n");
                });
                out.append(']');
            } else {
                inline(out, value);
            }
            out.append('\n');
        }
        for (String key : keys) {
            Object value = map.get(key);
            String child = path.isEmpty() ? key(key) : path + "." + key(key);
            if (value instanceof Map<?, ?> nested) {
                out.append("\n[").append(child).append("]\n");
                table(out, child, nested);
            } else if (isTableArray(value)) {
                for (Object element : (List<?>) value) {
                    out.append("\n[[").append(child).append("]]\n");
                    table(out, child, (Map<?, ?>) element);
                }
            }
        }
    }

    private static boolean isTableArray(Object value) {
        return value instanceof List<?> list && !list.isEmpty() && list.stream().allMatch(e -> e instanceof Map<?, ?>);
    }

    private static void inline(StringBuilder out, Object value) {
        if (value instanceof String s) {
            string(out, s);
        } else if (value instanceof List<?> list) {
            out.append('[');
            for (int i = 0; i < list.size(); i++) {
                out.append(i == 0 ? "" : ", ");
                inline(out, list.get(i));
            }
            out.append(']');
        } else if (value instanceof Map<?, ?> map) {
            out.append('{');
            String separator = " ";
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                out.append(separator).append(key(String.valueOf(entry.getKey()))).append(" = ");
                inline(out, entry.getValue());
                separator = ", ";
            }
            out.append(" }");
        } else {
            out.append(value);
        }
    }

    private static String key(String key) {
        if (key.matches("[A-Za-z0-9_-]+")) {
            return key;
        }
        StringBuilder out = new StringBuilder();
        string(out, key);
        return out.toString();
    }

    private static void string(StringBuilder out, String value) {
        out.append('"');
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '"' -> out.append("\\\"");
                case '\\' -> out.append("\\\\");
                case '\n' -> out.append("\\n");
                case '\r' -> out.append("\\r");
                case '\t' -> out.append("\\t");
                default -> {
                    if (c < 0x20 || c == 0x7f) {
                        out.append(String.format("\\u%04X", (int) c));
                    } else {
                        out.append(c);
                    }
                }
            }
        }
        out.append('"');
    }
}
