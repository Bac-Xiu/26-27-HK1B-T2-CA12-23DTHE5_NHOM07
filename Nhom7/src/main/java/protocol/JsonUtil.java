package protocol;

import java.util.LinkedHashMap;
import java.util.Map;

public class JsonUtil {

    public static String toJson(Map<String, String> map) {
        StringBuilder sb = new StringBuilder("{");
        boolean first = true;
        for (Map.Entry<String, String> entry : map.entrySet()) {
            if (!first) sb.append(",");
            first = false;
            sb.append("\"").append(escape(entry.getKey())).append("\":");
            String val = entry.getValue();
            if (val == null) {
                sb.append("\"\"");
            } else {
                sb.append("\"").append(escape(val)).append("\"");
            }
        }
        sb.append("}");
        return sb.toString();
    }

    public static Map<String, String> fromJson(String json) {
        Map<String, String> map = new LinkedHashMap<>();
        if (json == null) return map;
        String s = json.trim();
        if (s.isEmpty() || s.charAt(0) != '{') return map;

        int[] pos = {1};
        int len = s.length();
        while (pos[0] < len) {
            skipWs(s, pos);
            if (pos[0] >= len || s.charAt(pos[0]) == '}') break;
            String key = readString(s, pos);
            skipWs(s, pos);
            if (pos[0] < len && s.charAt(pos[0]) == ':') pos[0]++;
            skipWs(s, pos);
            String val = readValue(s, pos);
            map.put(key, val);
            skipWs(s, pos);
            if (pos[0] < len && s.charAt(pos[0]) == ',') pos[0]++;
        }
        return map;
    }

    private static void skipWs(String s, int[] pos) {
        while (pos[0] < s.length() && Character.isWhitespace(s.charAt(pos[0]))) {
            pos[0]++;
        }
    }

    private static String readValue(String s, int[] pos) {
        if (pos[0] >= s.length()) return "";
        if (s.charAt(pos[0]) == '"') {
            return readString(s, pos);
        }
        int start = pos[0];
        while (pos[0] < s.length() && s.charAt(pos[0]) != ',' && s.charAt(pos[0]) != '}') {
            pos[0]++;
        }
        String raw = s.substring(start, pos[0]).trim();
        return "null".equals(raw) ? "" : raw;
    }

    private static String readString(String s, int[] pos) {
        StringBuilder sb = new StringBuilder();
        if (pos[0] < s.length() && s.charAt(pos[0]) == '"') pos[0]++;
        while (pos[0] < s.length()) {
            char c = s.charAt(pos[0]++);
            if (c == '"') break;
            if (c == '\\' && pos[0] < s.length()) {
                char esc = s.charAt(pos[0]++);
                switch (esc) {
                    case '"' -> sb.append('"');
                    case '\\' -> sb.append('\\');
                    case '/' -> sb.append('/');
                    case 'b' -> sb.append('\b');
                    case 'f' -> sb.append('\f');
                    case 'n' -> sb.append('\n');
                    case 'r' -> sb.append('\r');
                    case 't' -> sb.append('\t');
                    case 'u' -> {
                        if (pos[0] + 4 <= s.length()) {
                            String hex = s.substring(pos[0], pos[0] + 4);
                            sb.append((char) Integer.parseInt(hex, 16));
                            pos[0] += 4;
                        }
                    }
                    default -> sb.append(esc);
                }
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    private static String escape(String text) {
        if (text == null) return "";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            switch (c) {
                case '"' -> sb.append("\\\"");
                case '\\' -> sb.append("\\\\");
                case '\b' -> sb.append("\\b");
                case '\f' -> sb.append("\\f");
                case '\n' -> sb.append("\\n");
                case '\r' -> sb.append("\\r");
                case '\t' -> sb.append("\\t");
                default -> {
                    if (c < 0x20) {
                        sb.append(String.format("\\u%04x", (int) c));
                    } else {
                        sb.append(c);
                    }
                }
            }
        }
        return sb.toString();
    }
}
