package server;

import crypto.CryptoManager;
import protocol.JsonUtil;
import protocol.Packet;
import protocol.SslHelper;

import javax.net.ssl.SSLServerSocket;
import javax.net.ssl.SSLSocket;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.*;

public class ChatServer {

    public static final int PORT = 8443;

    private static class UserRecord {

        final String username;
        final String passwordHash;
        final String publicKeyBase64;

        UserRecord(String username, String passwordHash, String publicKeyBase64) {
            this.username = username;
            this.passwordHash = passwordHash;
            this.publicKeyBase64 = publicKeyBase64;
        }
    }

    private final Map<String, UserRecord> users = new ConcurrentHashMap<>();
    private final Map<String, Set<String>> contacts = new ConcurrentHashMap<>();
    private final Map<String, ClientHandler> onlineClients = new ConcurrentHashMap<>();
    private final Map<String, Queue<Packet>> offlineQueues = new ConcurrentHashMap<>();
    private final Map<String, Set<String>> groups = new ConcurrentHashMap<>();
    private final ExecutorService pool = Executors.newCachedThreadPool();

    public void start() throws Exception {
        SSLServerSocket serverSocket = SslHelper.createServerSocket(PORT);
        System.out.println("=====================================================");
        System.out.println("[SERVER] E2EE Zero-Knowledge Relay Server (TLS)");
        System.out.println("[SERVER] Đang lắng nghe tại cổng " + PORT + "...");
        System.out.println("[SERVER] Lưu ý: Server chỉ thấy BẢN MÃ (Ciphertext).");
        System.out.println("=====================================================");

        while (true) {
            SSLSocket clientSocket = (SSLSocket) serverSocket.accept();
            pool.execute(new ClientHandler(clientSocket));
        }
    }

    private void deliverOrQueue(String targetUser, Packet packet) {
        ClientHandler target = onlineClients.get(targetUser);
        if (target != null) {
            target.sendPacket(packet);
        } else {
            offlineQueues.computeIfAbsent(targetUser, k -> new ConcurrentLinkedQueue<>()).add(packet);
            System.out.println("[OFFLINE QUEUE] Lưu bản mã cho [" + targetUser + "] | type=" + packet.type);
        }
    }

    private void sendContactList(String username) {
        ClientHandler handler = onlineClients.get(username);
        if (handler == null) {
            return;
        }

        Set<String> userContacts = contacts.getOrDefault(username, Collections.emptySet());
        Map<String, String> contactMap = new LinkedHashMap<>();
        for (String peer : userContacts) {
            UserRecord rec = users.get(peer);
            if (rec != null) {
                String status = onlineClients.containsKey(peer) ? "ONLINE" : "OFFLINE";
                contactMap.put(peer, status + "|" + rec.publicKeyBase64);
            }
        }
        Packet p = new Packet("CONTACT_LIST", "SERVER", username, JsonUtil.toJson(contactMap));
        handler.sendPacket(p);
    }

    private void notifyContactsStatusChanged(String username) {
        Set<String> peers = contacts.getOrDefault(username, Collections.emptySet());
        for (String peer : peers) {
            if (onlineClients.containsKey(peer)) {
                sendContactList(peer);
            }
        }
    }

    private String previewCipher(String cipher) {
        if (cipher == null) {
            return "";
        }
        return cipher.length() > 48 ? cipher.substring(0, 48) + "..." : cipher;
    }

    private class ClientHandler implements Runnable {

        private final SSLSocket socket;
        private DataInputStream in;
        private DataOutputStream out;
        private String currentUser = null;

        ClientHandler(SSLSocket socket) {
            this.socket = socket;
        }

        void sendPacket(Packet p) {
            try {
                Packet.send(out, p);
            } catch (IOException e) {
                System.err.println("[SERVER] Lỗi gửi tới " + currentUser + ": " + e.getMessage());
            }
        }

        @Override
        public void run() {
            try {
                in = new DataInputStream(socket.getInputStream());
                out = new DataOutputStream(socket.getOutputStream());

                while (true) {
                    Packet p = Packet.receive(in);
                    handlePacket(p);
                }
            } catch (EOFException ignored) {
                // Client đóng kết nối bình thường
            } catch (Exception e) {
                System.err.println("[SERVER] Ngắt kết nối (" + currentUser + "): " + e.getMessage());
            } finally {
                cleanup();
            }
        }

        private void handlePacket(Packet p) throws Exception {
            switch (p.type) {
                case "REGISTER" ->
                    handleRegister(p);
                case "LOGIN" ->
                    handleLogin(p);
                case "ADD_CONTACT" ->
                    handleAddContact(p);
                case "LIST_CONTACTS" -> {
                    if (currentUser != null) {
                        sendContactList(currentUser);
                    }
                }
                case "CHAT_1_1" -> {
                    p.from = currentUser;
                    System.out.println("[RELAY 1-1] " + p.from + " -> " + p.to
                            + " | Ciphertext=" + previewCipher(p.payload));
                    deliverOrQueue(p.to, p);
                }
                case "CREATE_GROUP" ->
                    handleCreateGroup(p);
                case "REMOVE_MEMBER" ->
                    handleRemoveMember(p);
                case "GROUP_MSG" ->
                    handleGroupMessage(p);
                case "FILE_CHUNK" ->
                    handleFileChunk(p);
                default ->
                    sendPacket(new Packet("ERROR", "SERVER", currentUser, "Loại gói tin không hỗ trợ: " + p.type));
            }
        }

        private void handleRegister(Packet p) throws Exception {
            String user = p.from.trim();
            if (user.isEmpty() || users.containsKey(user)) {
                sendPacket(new Packet("AUTH_FAIL", "SERVER", user, "Tên tài khoản không hợp lệ hoặc đã tồn tại."));
                return;
            }
            String hash = CryptoManager.hashPassword(p.payload, user);
            users.put(user, new UserRecord(user, hash, p.key));
            contacts.put(user, ConcurrentHashMap.newKeySet());
            completeLogin(user);
            System.out.println("[AUTH] Đăng ký thành công: " + user + " (đã lưu Public Key)");
        }

        private void handleLogin(Packet p) throws Exception {
            String user = p.from.trim();
            UserRecord rec = users.get(user);
            if (rec == null) {
                sendPacket(new Packet("AUTH_FAIL", "SERVER", user, "Tài khoản không tồn tại."));
                return;
            }
            String hash = CryptoManager.hashPassword(p.payload, user);
            if (!rec.passwordHash.equals(hash)) {
                sendPacket(new Packet("AUTH_FAIL", "SERVER", user, "Sai mật khẩu."));
                return;
            }
            if (onlineClients.containsKey(user)) {
                sendPacket(new Packet("AUTH_FAIL", "SERVER", user, "Tài khoản đang đăng nhập ở nơi khác."));
                return;
            }
            completeLogin(user);
            System.out.println("[AUTH] Đăng nhập thành công: " + user);
        }

        private void completeLogin(String user) {
            currentUser = user;
            onlineClients.put(user, this);
            sendPacket(new Packet("AUTH_OK", "SERVER", user, "Đăng nhập thành công!"));
            sendContactList(user);
            notifyContactsStatusChanged(user);

            // Xả hàng đợi bản mã ngoại tuyến nếu có
            Queue<Packet> queue = offlineQueues.remove(user);
            if (queue != null) {
                while (!queue.isEmpty()) {
                    sendPacket(queue.poll());
                }
            }
        }

        private void handleAddContact(Packet p) {
            if (currentUser == null) {
                return;
            }
            String target = p.to.trim();
            if (target.equals(currentUser) || !users.containsKey(target)) {
                sendPacket(new Packet("ERROR", "SERVER", currentUser, "Không tìm thấy người dùng: " + target));
                return;
            }
            contacts.computeIfAbsent(currentUser, k -> ConcurrentHashMap.newKeySet()).add(target);
            contacts.computeIfAbsent(target, k -> ConcurrentHashMap.newKeySet()).add(currentUser);
            sendContactList(currentUser);
            sendContactList(target);
        }

        private void handleCreateGroup(Packet p) {
            String groupId = p.to.trim();
            List<String> members = Arrays.stream(p.meta.split(","))
                    .map(String::trim)
                    .filter(s -> !s.isEmpty() && users.containsKey(s))
                    .toList();
            Set<String> memberSet = ConcurrentHashMap.newKeySet();
            memberSet.addAll(members);
            groups.put(groupId, memberSet);

            Map<String, String> wrappedKeys = JsonUtil.fromJson(p.payload);
            String membersCsv = String.join(",", memberSet);

            for (String m : memberSet) {
                Packet dist = new Packet("GROUP_KEY_DIST", currentUser, groupId, "CREATED");
                dist.meta = membersCsv;
                dist.key = wrappedKeys.getOrDefault(m, "");
                deliverOrQueue(m, dist);
            }
            System.out.println("[GROUP] Tạo nhóm E2EE [" + groupId + "] thành viên: " + membersCsv);
        }

        private void handleRemoveMember(Packet p) {
            String groupId = p.to.trim();
            String[] parts = p.meta.split(";", 2);
            if (parts.length < 2) {
                return;
            }
            String removedUser = parts[0].trim();
            String remainingCsv = parts[1].trim();

            Set<String> newMembers = ConcurrentHashMap.newKeySet();
            for (String m : remainingCsv.split(",")) {
                if (!m.trim().isEmpty()) {
                    newMembers.add(m.trim());
                }
            }
            groups.put(groupId, newMembers);

            deliverOrQueue(removedUser, new Packet("GROUP_REMOVED", currentUser, groupId,
                    "Bạn đã bị xóa khỏi nhóm " + groupId));

            Map<String, String> rotatedKeys = JsonUtil.fromJson(p.payload);
            for (String m : newMembers) {
                Packet dist = new Packet("GROUP_KEY_DIST", currentUser, groupId, "ROTATED");
                dist.meta = String.join(",", newMembers);
                dist.key = rotatedKeys.getOrDefault(m, "");
                deliverOrQueue(m, dist);
            }
            System.out.println("[GROUP] Xóa [" + removedUser + "] khỏi [" + groupId + "] & xoay vòng khóa nhóm.");
        }

        private void handleGroupMessage(Packet p) {
            p.from = currentUser;
            Set<String> members = groups.get(p.to);
            if (members == null || !members.contains(currentUser)) {
                sendPacket(new Packet("ERROR", "SERVER", currentUser, "Bạn không thuộc nhóm " + p.to));
                return;
            }
            System.out.println("[RELAY GROUP] [" + p.to + "] " + p.from
                    + " | Ciphertext=" + previewCipher(p.payload));
            for (String m : members) {
                if (!m.equals(currentUser)) {
                    deliverOrQueue(m, p);
                }
            }
        }

        private void handleFileChunk(Packet p) {
            p.from = currentUser;
            Map<String, String> metaMap = JsonUtil.fromJson(p.meta);
            boolean isGroup = "true".equals(metaMap.get("isGroup"));
            System.out.println("[RELAY FILE] " + p.from + " -> " + p.to
                    + " | chunk=" + metaMap.get("chunkIndex") + "/" + metaMap.get("totalChunks")
                    + " | Cipher=" + previewCipher(p.payload));

            if (isGroup) {
                Set<String> members = groups.get(p.to);
                if (members != null && members.contains(currentUser)) {
                    for (String m : members) {
                        if (!m.equals(currentUser)) {
                            deliverOrQueue(m, p);
                        }
                    }
                }
            } else {
                deliverOrQueue(p.to, p);
            }
        }

        private void cleanup() {
            if (currentUser != null) {
                onlineClients.remove(currentUser);
                notifyContactsStatusChanged(currentUser);
                System.out.println("[SERVER] Đã ngắt kết nối: " + currentUser);
            }
            try {
                socket.close();
            } catch (IOException ignored) {
            }
        }
    }

    public static void main(String[] args) throws Exception {
        System.setOut(new java.io.PrintStream(
                new java.io.FileOutputStream(java.io.FileDescriptor.out),
                true,
                java.nio.charset.StandardCharsets.UTF_8));
        System.setErr(new java.io.PrintStream(
                new java.io.FileOutputStream(java.io.FileDescriptor.err),
                true,
                java.nio.charset.StandardCharsets.UTF_8));

        new ChatServer().start();
    }
}
