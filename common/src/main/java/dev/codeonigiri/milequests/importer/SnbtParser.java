package dev.codeonigiri.milequests.importer;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

public final class SnbtParser {
    private static final Pattern INTEGER = Pattern.compile("[+-]?[0-9]+[bBsSlL]?");
    private static final Pattern DECIMAL = Pattern.compile(
            "[+-]?(?:[0-9]+(?:\\.[0-9]*)?|\\.[0-9]+)(?:[eE][+-]?[0-9]+)?[fFdD]?");
    private final String input;
    private int offset;

    private SnbtParser(String input) {
        this.input = input;
    }

    public static Map<String, Object> parse(String input) {
        SnbtParser parser = new SnbtParser(input);
        Map<String, Object> result = parser.compound(0);
        parser.space();
        if (!parser.end()) {
            throw parser.error("Unexpected trailing input");
        }
        return result;
    }

    private Map<String, Object> compound(int depth) {
        expect('{');
        Map<String, Object> result = new LinkedHashMap<>();
        while (!take('}')) {
            String key = token(true);
            expect(':');
            result.put(key, value(depth + 1));
            take(',');
        }
        return result;
    }

    private List<Object> list(int depth) {
        expect('[');
        space();
        if (offset + 1 < input.length() && "ILB".indexOf(input.charAt(offset)) >= 0
                && input.charAt(offset + 1) == ';') {
            offset += 2;
        }
        List<Object> result = new ArrayList<>();
        while (!take(']')) {
            result.add(value(depth + 1));
            take(',');
        }
        return result;
    }

    private Object value(int depth) {
        if (depth > 128) {
            throw error("SNBT nesting is too deep");
        }
        space();
        if (peek('{')) {
            return compound(depth);
        }
        if (peek('[')) {
            return list(depth);
        }
        boolean quoted = peek('"') || peek('\'');
        String raw = token(false);
        if (!quoted) {
            if (raw.equalsIgnoreCase("true") || raw.equalsIgnoreCase("false")) {
                return Boolean.valueOf(raw);
            }
            char last = raw.charAt(raw.length() - 1);
            String number = Character.isLetter(last) ? raw.substring(0, raw.length() - 1) : raw;
            if (INTEGER.matcher(raw).matches()) {
                try {
                    return Long.valueOf(number);
                } catch (NumberFormatException e) {
                    throw error("Integer out of range");
                }
            }
            if (DECIMAL.matcher(raw).matches()) {
                return Double.valueOf(number);
            }
        }
        return raw;
    }

    private String token(boolean key) {
        space();
        if (peek('"') || peek('\'')) {
            return quoted();
        }
        int start = offset;
        while (!end()) {
            char c = input.charAt(offset);
            if (Character.isWhitespace(c) || "{}[],;".indexOf(c) >= 0 || key && c == ':' || comment()) {
                break;
            }
            offset++;
        }
        if (start == offset) {
            throw error(key ? "Expected key" : "Expected value");
        }
        return input.substring(start, offset);
    }

    private String quoted() {
        char quote = input.charAt(offset++);
        StringBuilder result = new StringBuilder();
        while (!end()) {
            char c = input.charAt(offset++);
            if (c == quote) {
                return result.toString();
            }
            if (c == '\\' && !end()) {
                char escape = input.charAt(offset++);
                switch (escape) {
                    case 'n' -> result.append('\n');
                    case 'r' -> result.append('\r');
                    case 't' -> result.append('\t');
                    case 'b' -> result.append('\b');
                    case 'f' -> result.append('\f');
                    case '\\', '"', '\'' -> result.append(escape);
                    case 'u' -> {
                        if (offset + 4 > input.length()) {
                            throw error("Incomplete Unicode escape");
                        }
                        try {
                            result.append((char) Integer.parseInt(input.substring(offset, offset + 4), 16));
                        } catch (NumberFormatException e) {
                            throw error("Invalid Unicode escape");
                        }
                        offset += 4;
                    }
                    default -> result.append('\\').append(escape);
                }
            } else {
                result.append(c);
            }
        }
        throw error("Unterminated string");
    }

    private void expect(char c) {
        if (!take(c)) {
            throw error("Expected '" + c + "'");
        }
    }

    private boolean take(char c) {
        space();
        if (peek(c)) {
            offset++;
            return true;
        }
        return false;
    }

    private boolean peek(char c) {
        return !end() && input.charAt(offset) == c;
    }

    private boolean end() {
        return offset == input.length();
    }

    private boolean comment() {
        return peek('#') || input.startsWith("//", offset);
    }

    private void space() {
        while (!end()) {
            if (Character.isWhitespace(input.charAt(offset)) || peek('\ufeff')) {
                offset++;
            } else if (comment()) {
                while (!end() && !peek('\n') && !peek('\r')) {
                    offset++;
                }
            } else {
                return;
            }
        }
    }

    private IllegalArgumentException error(String message) {
        int line = 1;
        int column = 1;
        for (int i = 0; i < offset; i++) {
            if (input.charAt(i) == '\n') {
                line++;
                column = 1;
            } else {
                column++;
            }
        }
        return new IllegalArgumentException(message + " at line " + line + ", column " + column);
    }
}
