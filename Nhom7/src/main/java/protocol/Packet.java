package protocol;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

public class Packet {
    public String type = "";
    public String from = "";
    public String to = "";
    public String payload = "";
    public String key = "";
    public String meta = "";
    public long timestamp = System.currentTimeMillis();

    public Packet() {}

    public Packet(String type, String from, String to, String payload) {
        this.type = type;
        this.from = from;
        this.to = to;
        this.payload = payload;
        this.timestamp = System.currentTimeMillis();
    }

    public String toJson() {
        Map<String, String> map = new LinkedHashMap<>();
        map.put("type", type);
        map.put("from", from);
        map.put("to", to);
        map.put("payload", payload);
        map.put("key", key);
        map.put("meta", meta);
        map.put("timestamp", String.valueOf(timestamp));
        return JsonUtil.toJson(map);
    }

    public static Packet fromJson(String json) {
        Map<String, String> map = JsonUtil.fromJson(json);
        Packet p = new Packet();
        p.type = map.getOrDefault("type", "");
        p.from = map.getOrDefault("from", "");
        p.to = map.getOrDefault("to", "");
        p.payload = map.getOrDefault("payload", "");
        p.key = map.getOrDefault("key", "");
        p.meta = map.getOrDefault("meta", "");
        try {
            p.timestamp = Long.parseLong(map.getOrDefault("timestamp", "0"));
        } catch (NumberFormatException ignored) {
            p.timestamp = System.currentTimeMillis();
        }
        return p;
    }

    // TCP Length-Prefixed Framing: tránh dính gói và phân mảnh gói tin
    public static void send(DataOutputStream out, Packet packet) throws IOException {
        byte[] data = packet.toJson().getBytes(StandardCharsets.UTF_8);
        synchronized (out) {
            out.writeInt(data.length);
            out.write(data);
            out.flush();
        }
    }

    public static Packet receive(DataInputStream in) throws IOException {
        int len = in.readInt();
        if (len <= 0 || len > 10 * 1024 * 1024) {
            throw new IOException("Kích thước gói tin không hợp lệ: " + len);
        }
        byte[] data = new byte[len];
        in.readFully(data);
        String json = new String(data, StandardCharsets.UTF_8);
        return fromJson(json);
    }
}
