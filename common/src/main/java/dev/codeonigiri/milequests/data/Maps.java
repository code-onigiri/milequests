package dev.codeonigiri.milequests.data;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Typed access to the string-keyed maps that quest files and packets are decoded into. */
public final class Maps {
    private Maps() {
    }

    public static String str(Map<String, Object> map, String key, String fallback) {
        return map.get(key) instanceof String s ? s : fallback;
    }

    public static String str(Map<String, Object> map, String key) {
        return str(map, key, "");
    }

    public static long num(Map<String, Object> map, String key, long fallback) {
        return map.get(key) instanceof Number n ? n.longValue() : fallback;
    }

    public static double decimal(Map<String, Object> map, String key, double fallback) {
        return map.get(key) instanceof Number n ? n.doubleValue() : fallback;
    }

    public static boolean bool(Map<String, Object> map, String key) {
        return Boolean.TRUE.equals(map.get(key));
    }

    public static List<String> strings(Map<String, Object> map, String key) {
        List<String> result = new ArrayList<>();
        if (map.get(key) instanceof List<?> list) {
            for (Object value : list) {
                result.add(String.valueOf(value));
            }
        }
        return result;
    }

    /** Copies of the maps in a list, safe to modify. */
    public static List<Map<String, Object>> maps(Map<String, Object> map, String key) {
        List<Map<String, Object>> result = new ArrayList<>();
        if (map.get(key) instanceof List<?> list) {
            for (Object value : list) {
                if (value instanceof Map<?, ?> m) {
                    result.add(copy(m));
                }
            }
        }
        return result;
    }

    /** Removes those of {@code keys} whose value says no more than leaving them out. */
    public static void removeEmpty(Map<String, Object> map, List<String> keys) {
        for (String key : keys) {
            Object value = map.get(key);
            if ("".equals(value) || Boolean.FALSE.equals(value) || value instanceof List<?> list && list.isEmpty()) {
                map.remove(key);
            }
        }
    }

    public static Map<String, Object> copy(Map<?, ?> source) {
        Map<String, Object> result = new LinkedHashMap<>();
        source.forEach((key, value) -> result.put(String.valueOf(key), copyValue(value)));
        return result;
    }

    static Map<String, Object> readOnly(Map<?, ?> source) {
        Map<String, Object> result = new LinkedHashMap<>();
        source.forEach((key, value) -> result.put(String.valueOf(key), readOnlyValue(value)));
        return Collections.unmodifiableMap(result);
    }

    private static Object readOnlyValue(Object value) {
        if (value instanceof Map<?, ?> map) {
            return readOnly(map);
        }
        if (value instanceof List<?> list) {
            return list.stream().map(Maps::readOnlyValue).toList();
        }
        return value;
    }

    private static Object copyValue(Object value) {
        if (value instanceof Map<?, ?> map) {
            return copy(map);
        }
        if (value instanceof List<?> list) {
            List<Object> result = new ArrayList<>();
            list.forEach(element -> result.add(copyValue(element)));
            return result;
        }
        return value;
    }
}
