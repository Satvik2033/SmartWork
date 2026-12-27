package com.smartwork.erp.util;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class Json {
    private Json() {
    }

    public static Object parse(String text) {
        Parser parser = new Parser(text);
        Object value = parser.value();
        parser.whitespace();
        if (parser.position != text.length()) {
            throw new IllegalArgumentException("Unexpected content after JSON value");
        }
        return value;
    }

    @SuppressWarnings("unchecked")
    public static Map<String, Object> object(Object value) {
        if (!(value instanceof Map<?, ?>)) {
            throw new IllegalArgumentException("Expected a JSON object");
        }
        return (Map<String, Object>) value;
    }

    public static String stringify(Object value) {
        if (value == null) {
            return "null";
        }
        if (value instanceof String text) {
            return quote(text);
        }
        if (value instanceof Number || value instanceof Boolean) {
            return value.toString();
        }
        if (value instanceof Map<?, ?> map) {
            List<String> parts = new ArrayList<>();
            map.forEach((key, item) -> parts.add(quote(String.valueOf(key)) + ":" + stringify(item)));
            return "{" + String.join(",", parts) + "}";
        }
        if (value instanceof Iterable<?> values) {
            List<String> parts = new ArrayList<>();
            values.forEach(item -> parts.add(stringify(item)));
            return "[" + String.join(",", parts) + "]";
        }
        throw new IllegalArgumentException("Unsupported JSON value");
    }

    private static String quote(String value) {
        StringBuilder result = new StringBuilder("\"");
        for (int i = 0; i < value.length(); i++) {
            char character = value.charAt(i);
            switch (character) {
                case '"' -> result.append("\\\"");
                case '\\' -> result.append("\\\\");
                case '\b' -> result.append("\\b");
                case '\f' -> result.append("\\f");
                case '\n' -> result.append("\\n");
                case '\r' -> result.append("\\r");
                case '\t' -> result.append("\\t");
                default -> {
                    if (character < 0x20) {
                        result.append(String.format("\\u%04x", (int) character));
                    } else {
                        result.append(character);
                    }
                }
            }
        }
        return result.append('"').toString();
    }

    private static final class Parser {
        private final String text;
        private int position;

        private Parser(String text) {
            this.text = text;
        }

        private Object value() {
            whitespace();
            if (position >= text.length()) {
                throw new IllegalArgumentException("Unexpected end of JSON");
            }
            return switch (text.charAt(position)) {
                case '{' -> objectValue();
                case '[' -> arrayValue();
                case '"' -> stringValue();
                case 't' -> literal("true", Boolean.TRUE);
                case 'f' -> literal("false", Boolean.FALSE);
                case 'n' -> literal("null", null);
                default -> numberValue();
            };
        }

        private Map<String, Object> objectValue() {
            position++;
            Map<String, Object> result = new LinkedHashMap<>();
            whitespace();
            if (take('}')) {
                return result;
            }
            do {
                whitespace();
                if (position >= text.length() || text.charAt(position) != '"') {
                    throw new IllegalArgumentException("Expected a JSON object key");
                }
                String key = stringValue();
                whitespace();
                expect(':');
                if (result.containsKey(key)) {
                    throw new IllegalArgumentException("Duplicate JSON object key");
                }
                result.put(key, value());
                whitespace();
                if (take('}')) {
                    return result;
                }
                expect(',');
            } while (true);
        }

        private List<Object> arrayValue() {
            position++;
            List<Object> result = new ArrayList<>();
            whitespace();
            if (take(']')) {
                return result;
            }
            do {
                result.add(value());
                whitespace();
                if (take(']')) {
                    return result;
                }
                expect(',');
            } while (true);
        }

        private String stringValue() {
            expect('"');
            StringBuilder result = new StringBuilder();
            while (position < text.length()) {
                char character = text.charAt(position++);
                if (character == '"') {
                    return result.toString();
                }
                if (character != '\\') {
                    if (character < 0x20) {
                        throw new IllegalArgumentException("Invalid control character");
                    }
                    result.append(character);
                    continue;
                }
                if (position >= text.length()) {
                    throw new IllegalArgumentException("Invalid escape sequence");
                }
                char escaped = text.charAt(position++);
                switch (escaped) {
                    case '"', '\\', '/' -> result.append(escaped);
                    case 'b' -> result.append('\b');
                    case 'f' -> result.append('\f');
                    case 'n' -> result.append('\n');
                    case 'r' -> result.append('\r');
                    case 't' -> result.append('\t');
                    case 'u' -> {
                        if (position + 4 > text.length()) {
                            throw new IllegalArgumentException("Invalid unicode escape");
                        }
                        try {
                            result.append((char) Integer.parseInt(text.substring(position, position + 4), 16));
                        } catch (NumberFormatException e) {
                            throw new IllegalArgumentException("Invalid unicode escape", e);
                        }
                        position += 4;
                    }
                    default -> throw new IllegalArgumentException("Invalid escape sequence");
                }
            }
            throw new IllegalArgumentException("Unterminated JSON string");
        }

        private Object numberValue() {
            int start = position;
            if (take('-') && position >= text.length()) {
                throw new IllegalArgumentException("Invalid JSON number");
            }
            if (take('0')) {
                if (position < text.length() && Character.isDigit(text.charAt(position))) {
                    throw new IllegalArgumentException("Leading zero in JSON number");
                }
            } else {
                digits(true);
            }
            if (take('.')) {
                digits(true);
            }
            if (take('e') || take('E')) {
                if (!take('+')) {
                    take('-');
                }
                digits(true);
            }
            if (position == start) {
                throw new IllegalArgumentException("Expected a JSON value");
            }
            String number = text.substring(start, position);
            try {
                if (number.contains(".") || number.contains("e") || number.contains("E")) {
                    return Double.parseDouble(number);
                }
                return Long.parseLong(number);
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException("Invalid JSON number", e);
            }
        }

        private void digits(boolean required) {
            int start = position;
            while (position < text.length() && Character.isDigit(text.charAt(position))) {
                position++;
            }
            if (required && position == start) {
                throw new IllegalArgumentException("Expected a digit");
            }
        }

        private Object literal(String expected, Object value) {
            if (!text.startsWith(expected, position)) {
                throw new IllegalArgumentException("Invalid JSON literal");
            }
            position += expected.length();
            return value;
        }

        private void whitespace() {
            while (position < text.length() && " \t\r\n".indexOf(text.charAt(position)) >= 0) {
                position++;
            }
        }

        private boolean take(char expected) {
            if (position < text.length() && text.charAt(position) == expected) {
                position++;
                return true;
            }
            return false;
        }

        private void expect(char expected) {
            if (!take(expected)) {
                throw new IllegalArgumentException("Expected '" + expected + "'");
            }
        }
    }
}
