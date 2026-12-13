package skidded.core.json;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Minimal JSON, no dependency: object {@link LinkedHashMap}, array {@link ArrayList}, number {@link Double}, text, boolean,
 * null. Reads a text that may come from the network or from someone else's file: depth limited to {@value #MAX_DEPTH}, every error
 * throws {@link IllegalArgumentException} with the position, never anything else.
 */
public final class Json {
    public static final int MAX_DEPTH = 128;

    private Json() {
    }

    public static Object parse(String text) {
        Parser p = new Parser(text);
        p.skip();
        Object value = p.value(0);
        p.skip();
        if (p.i != text.length()) throw p.error("texte apres la valeur");
        return value;
    }

    // --- typed accessors: a value of the wrong type yields the default value, never an exception ---

    @SuppressWarnings("unchecked")
    public static Map<String, Object> obj(Object v) {
        return v instanceof Map ? (Map<String, Object>) v : Collections.<String, Object>emptyMap();
    }

    @SuppressWarnings("unchecked")
    public static List<Object> arr(Object v) {
        return v instanceof List ? (List<Object>) v : Collections.emptyList();
    }

    public static double num(Object v, double fallback) {
        return v instanceof Double ? ((Double) v).doubleValue() : fallback;
    }

    public static int integer(Object v, int fallback) {
        return v instanceof Double ? (int) Math.round(((Double) v).doubleValue()) : fallback;
    }

    public static String str(Object v, String fallback) {
        return v instanceof String ? (String) v : fallback;
    }

    public static boolean bool(Object v, boolean fallback) {
        return v instanceof Boolean ? ((Boolean) v).booleanValue() : fallback;
    }

    public static Object get(Object container, String key) {
        return obj(container).get(key);
    }

    public static Object at(Object container, int index) {
        List<Object> list = arr(container);
        return index >= 0 && index < list.size() ? list.get(index) : null;
    }

    // --- writing ---

    public static String write(Object value, boolean pretty) {
        StringBuilder sb = new StringBuilder();
        write(sb, value, pretty, 0);
        return sb.toString();
    }

    private static void write(StringBuilder sb, Object v, boolean pretty, int depth) {
        if (v == null) {
            sb.append("null");
        } else if (v instanceof String) {
            quote(sb, (String) v);
        } else if (v instanceof Boolean) {
            sb.append(v);
        } else if (v instanceof Number) {
            double d = ((Number) v).doubleValue();
            if (Double.isNaN(d) || Double.isInfinite(d)) sb.append("null");
            else if (d == Math.rint(d) && Math.abs(d) < 1e15) sb.append((long) d);
            else sb.append(d);
        } else if (v instanceof Map) {
            Map<?, ?> m = (Map<?, ?>) v;
            if (m.isEmpty()) {
                sb.append("{}");
                return;
            }
            sb.append('{');
            boolean first = true;
            for (Map.Entry<?, ?> e : m.entrySet()) {
                if (!first) sb.append(',');
                first = false;
                newline(sb, pretty, depth + 1);
                quote(sb, String.valueOf(e.getKey()));
                sb.append(pretty ? ": " : ":");
                write(sb, e.getValue(), pretty, depth + 1);
            }
            newline(sb, pretty, depth);
            sb.append('}');
        } else if (v instanceof Iterable) {
            Iterable<?> it = (Iterable<?>) v;
            boolean first = true;
            sb.append('[');
            for (Object o : it) {
                if (!first) sb.append(',');
                first = false;
                newline(sb, pretty, depth + 1);
                write(sb, o, pretty, depth + 1);
            }
            if (!first) newline(sb, pretty, depth);
            sb.append(']');
        } else {
            quote(sb, v.toString());
        }
    }

    private static void newline(StringBuilder sb, boolean pretty, int depth) {
        if (!pretty) return;
        sb.append('\n');
        for (int i = 0; i < depth; i++) sb.append("  ");
    }

    private static void quote(StringBuilder sb, String s) {
        sb.append('"');
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"': sb.append("\\\""); break;
                case '\\': sb.append("\\\\"); break;
                case '\n': sb.append("\\n"); break;
                case '\r': sb.append("\\r"); break;
                case '\t': sb.append("\\t"); break;
                default:
                    if (c < 0x20) sb.append(String.format("\\u%04x", (int) c));
                    else sb.append(c);
            }
        }
        sb.append('"');
    }

    // --- reading ---

    private static final class Parser {
        private final String s;
        private int i;

        Parser(String s) {
            this.s = s;
        }

        IllegalArgumentException error(String what) {
            return new IllegalArgumentException("JSON invalide a la position " + i + " : " + what);
        }

        void skip() {
            while (i < s.length()) {
                char c = s.charAt(i);
                if (c == ' ' || c == '\n' || c == '\r' || c == '\t' || c == '﻿') i++;
                else break;
            }
        }

        Object value(int depth) {
            if (depth > MAX_DEPTH) throw error("imbrication trop profonde");
            if (i >= s.length()) throw error("fin inattendue");
            char c = s.charAt(i);
            if (c == '{') return object(depth);
            if (c == '[') return array(depth);
            if (c == '"') return string();
            if (s.startsWith("true", i)) {
                i += 4;
                return Boolean.TRUE;
            }
            if (s.startsWith("false", i)) {
                i += 5;
                return Boolean.FALSE;
            }
            if (s.startsWith("null", i)) {
                i += 4;
                return null;
            }
            return number();
        }

        Object object(int depth) {
            Map<String, Object> map = new LinkedHashMap<String, Object>();
            i++;
            skip();
            if (i < s.length() && s.charAt(i) == '}') {
                i++;
                return map;
            }
            while (true) {
                skip();
                if (i >= s.length() || s.charAt(i) != '"') throw error("cle attendue");
                String key = string();
                skip();
                if (i >= s.length() || s.charAt(i) != ':') throw error("':' attendu");
                i++;
                skip();
                map.put(key, value(depth + 1));
                skip();
                if (i >= s.length()) throw error("fin inattendue");
                char c = s.charAt(i++);
                if (c == '}') return map;
                if (c != ',') throw error("',' ou '}' attendu");
            }
        }

        Object array(int depth) {
            List<Object> list = new ArrayList<Object>();
            i++;
            skip();
            if (i < s.length() && s.charAt(i) == ']') {
                i++;
                return list;
            }
            while (true) {
                skip();
                list.add(value(depth + 1));
                skip();
                if (i >= s.length()) throw error("fin inattendue");
                char c = s.charAt(i++);
                if (c == ']') return list;
                if (c != ',') throw error("',' ou ']' attendu");
            }
        }

        String string() {
            StringBuilder sb = new StringBuilder();
            i++;
            while (true) {
                if (i >= s.length()) throw error("texte non termine");
                char c = s.charAt(i++);
                if (c == '"') return sb.toString();
                if (c != '\\') {
                    sb.append(c);
                    continue;
                }
                if (i >= s.length()) throw error("echappement tronque");
                char e = s.charAt(i++);
                switch (e) {
                    case 'n': sb.append('\n'); break;
                    case 'r': sb.append('\r'); break;
                    case 't': sb.append('\t'); break;
                    case 'b': sb.append('\b'); break;
                    case 'f': sb.append('\f'); break;
                    case 'u':
                        if (i + 4 > s.length()) throw error("\\u tronque");
                        if (s.charAt(i) == '+' || s.charAt(i) == '-') throw error("\\u invalide");   // parseInt would accept a sign
                        try {
                            sb.append((char) Integer.parseInt(s.substring(i, i + 4), 16));
                        } catch (NumberFormatException ex) {
                            throw error("\\u invalide");
                        }
                        i += 4;
                        break;
                    default: sb.append(e);
                }
            }
        }

        Object number() {
            int start = i;
            while (i < s.length()) {
                char c = s.charAt(i);
                if ((c >= '0' && c <= '9') || c == '-' || c == '+' || c == '.' || c == 'e' || c == 'E') i++;
                else break;
            }
            if (start == i) throw error("valeur inattendue '" + s.charAt(i) + "'");
            try {
                return Double.valueOf(s.substring(start, i));
            } catch (NumberFormatException e) {
                throw error("nombre invalide");
            }
        }
    }
}
