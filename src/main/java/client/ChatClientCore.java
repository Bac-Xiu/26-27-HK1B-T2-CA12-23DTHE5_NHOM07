package client;

import crypto.CryptoManager;
import feature.FileTransferManager;
import feature.GroupManager;
import protocol.JsonUtil;
import protocol.Packet;
import protocol.SslHelper;

import javax.crypto.SecretKey;
import javax.net.ssl.SSLSocket;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.security.KeyPair;
import java.security.PublicKey;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

public class ChatClientCore {
    public interface ClientListener {
        void onAuthResult(boolean success, String message);
        void onContactsUpdated();
        void onGroupsUpdated();
        void onMessageAppended(String conversationId, String formattedLine);
        void onSystemNotice(String message);
    }

    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("HH:mm:ss");

    private final ClientListener listener;
    private SSLSocket socket;
    private DataInputStream in;
    private DataOutputStream out;

    private String username;
    private KeyPair myKeyPair;
    private String myPublicKeyBase64;
    private OfflineStorage offlineStorage;

    private final GroupManager groupManager = new GroupManager();
    private final FileTransferManager fileManager = new FileTransferManager();

    private final Map<String, String> contactPublicKeys = new ConcurrentHashMap<>();
    private final Map<String, String> contactStatuses = new ConcurrentHashMap<>();
    private final Map<String, List<String>> conversations = new ConcurrentHashMap<>();

    public ChatClientCore(ClientListener listener) {
        this.listener = listener;
    }

    public void connect(String host, int port) throws Exception {
        socket = SslHelper.createClientSocket(host, port);
        in = new DataInputStream(socket.getInputStream());
        out = new DataOutputStream(socket.getOutputStream());

        Thread reader = new Thread(this::listenLoop, "Client-Listener");
        reader.setDaemon(true);
        reader.start();
    }

    public void authenticate(boolean isRegister, String username, String password) throws Exception {
        this.username = username.trim();
        this.myKeyPair = CryptoManager.loadOrCreateLocalKeys(this.username, password);
        this.myPublicKeyBase64 = CryptoManager.encodeKey(myKeyPair.getPublic());

        SecretKey storageKey = CryptoManager.deriveKeyFromPassword(password, "STORAGE_KEY_" + this.username);
        this.offlineStorage = new OfflineStorage(this.username, storageKey);

        Packet p = new Packet(isRegister ? "REGISTER" : "LOGIN", this.username, "SERVER", password);
        p.key = this.myPublicKeyBase64;
        Packet.send(out, p);
    }

    public void addContact(String peerUsername) throws Exception {
        Packet.send(out, new Packet("ADD_CONTACT", username, peerUsername.trim(), ""));
    }

    public void sendDirectMessage(String peer, String plainText) throws Exception {
        String peerPubB64 = contactPublicKeys.get(peer);
        if (peerPubB64 == null) throw new IllegalStateException("Chưa có Public Key của " + peer);

        PublicKey peerPub = CryptoManager.decodePublicKey(peerPubB64);
        SecretKey sessionKey = CryptoManager.generateAesKey();
        String cipherText = CryptoManager.encryptAesText(plainText, sessionKey);
        String wrappedKey = CryptoManager.encryptRsa(sessionKey.getEncoded(), peerPub);

        Packet p = new Packet("CHAT_1_1", username, peer, cipherText);
        p.key = wrappedKey;
        Packet.send(out, p);

        recordAndNotify("DM:" + peer, formatLine("Bạn", plainText));
    }

    public void createGroup(String groupId, List<String> otherMembers) throws Exception {
        List<String> allMembers = new ArrayList<>();
        allMembers.add(username);
        for (String m : otherMembers) {
            if (!allMembers.contains(m)) allMembers.add(m);
        }

        SecretKey groupKey = groupManager.createGroup(groupId, allMembers);
        Map<String, String> pubMap = new HashMap<>(contactPublicKeys);
        pubMap.put(username, myPublicKeyBase64);

        Map<String, String> wrappedKeys = groupManager.wrapGroupKeyForMembers(groupKey, allMembers, pubMap);

        Packet p = new Packet("CREATE_GROUP", username, groupId, JsonUtil.toJson(wrappedKeys));
        p.meta = String.join(",", allMembers);
        Packet.send(out, p);
    }

    public void removeMemberFromGroup(String groupId, String removedMember) throws Exception {
        SecretKey newKey = groupManager.rotateGroupKey(groupId, removedMember);
        List<String> remaining = groupManager.getGroupMembers(groupId);

        Map<String, String> pubMap = new HashMap<>(contactPublicKeys);
        pubMap.put(username, myPublicKeyBase64);
        Map<String, String> wrappedKeys = groupManager.wrapGroupKeyForMembers(newKey, remaining, pubMap);

        Packet p = new Packet("REMOVE_MEMBER", username, groupId, JsonUtil.toJson(wrappedKeys));
        p.meta = removedMember + ";" + String.join(",", remaining);
        Packet.send(out, p);
    }

    public void sendGroupMessage(String groupId, String plainText) throws Exception {
        SecretKey groupKey = groupManager.getGroupKey(groupId);
        if (groupKey == null) throw new IllegalStateException("Chưa có khóa cho nhóm " + groupId);

        String cipherText = CryptoManager.encryptAesText(plainText, groupKey);
        Packet p = new Packet("GROUP_MSG", username, groupId, cipherText);
        Packet.send(out, p);

        recordAndNotify("GRP:" + groupId, formatLine("Bạn", plainText));
    }

    public void sendFile(String target, boolean isGroup, File file) throws Exception {
        PublicKey peerPub = null;
        SecretKey groupKey = null;
        if (isGroup) {
            groupKey = groupManager.getGroupKey(target);
            if (groupKey == null) throw new IllegalStateException("Không có khóa nhóm " + target);
        } else {
            String pubB64 = contactPublicKeys.get(target);
            if (pubB64 == null) throw new IllegalStateException("Không có Public Key của " + target);
            peerPub = CryptoManager.decodePublicKey(pubB64);
        }

        List<Packet> chunks = FileTransferManager.prepareEncryptedFilePackets(
                username, target, isGroup, file, peerPub, groupKey
        );
        for (Packet chunk : chunks) {
            Packet.send(out, chunk);
        }
        String convId = (isGroup ? "GRP:" : "DM:") + target;
        recordAndNotify(convId, formatLine("Bạn", "[Đã gửi tệp mã hóa E2EE] " + file.getName()
                + " (" + chunks.size() + " phần)"));
    }

    private void listenLoop() {
        try {
            while (true) {
                Packet p = Packet.receive(in);
                handleIncoming(p);
            }
        } catch (Exception e) {
            listener.onSystemNotice("Mất kết nối tới Server: " + e.getMessage());
        }
    }

    private void handleIncoming(Packet p) throws Exception {
        switch (p.type) {
            case "AUTH_OK" -> {
                Map<String, List<String>> loaded = offlineStorage.loadAllHistory();
                conversations.putAll(loaded);
                listener.onAuthResult(true, p.payload);
            }
            case "AUTH_FAIL" -> listener.onAuthResult(false, p.payload);
            case "CONTACT_LIST" -> {
                Map<String, String> parsed = JsonUtil.fromJson(p.payload);
                contactPublicKeys.clear();
                contactStatuses.clear();
                for (Map.Entry<String, String> e : parsed.entrySet()) {
                    String[] parts = e.getValue().split("\\|", 2);
                    if (parts.length == 2) {
                        contactStatuses.put(e.getKey(), parts[0]);
                        contactPublicKeys.put(e.getKey(), parts[1]);
                    }
                }
                listener.onContactsUpdated();
            }
            case "CHAT_1_1" -> {
                byte[] rawAes = CryptoManager.decryptRsa(p.key, myKeyPair.getPrivate());
                SecretKey sessionKey = CryptoManager.decodeAesKey(Base64.getEncoder().encodeToString(rawAes));
                String plain = CryptoManager.decryptAesText(p.payload, sessionKey);
                recordAndNotify("DM:" + p.from, formatLine(p.from, plain));
            }
            case "GROUP_KEY_DIST" -> {
                String groupId = p.to;
                List<String> members = Arrays.stream(p.meta.split(","))
                        .map(String::trim).filter(s -> !s.isEmpty()).toList();
                SecretKey gKey = groupManager.unwrapGroupKey(p.key, myKeyPair.getPrivate());
                groupManager.storeGroupKey(groupId, gKey);
                groupManager.setGroupMembers(groupId, members);
                listener.onGroupsUpdated();

                String notice = "ROTATED".equals(p.payload)
                        ? "[Hệ thống] Khóa nhóm đã được xoay vòng (Key Rotation). Thành viên: " + p.meta
                        : "[Hệ thống] Đã tham gia nhóm E2EE [" + groupId + "]. Thành viên: " + p.meta;
                recordAndNotify("GRP:" + groupId, notice);
            }
            case "GROUP_REMOVED" -> {
                groupManager.removeGroupLocally(p.to);
                listener.onGroupsUpdated();
                listener.onSystemNotice(p.payload);
            }
            case "GROUP_MSG" -> {
                SecretKey gKey = groupManager.getGroupKey(p.to);
                if (gKey != null) {
                    String plain = CryptoManager.decryptAesText(p.payload, gKey);
                    recordAndNotify("GRP:" + p.to, formatLine(p.from, plain));
                }
            }
            case "FILE_CHUNK" -> {
                Map<String, String> meta = JsonUtil.fromJson(p.meta);
                boolean isGroup = "true".equals(meta.get("isGroup"));
                FileTransferManager.FileReceiveResult res =
                        fileManager.handleIncomingChunk(p, username, myKeyPair.getPrivate(), groupManager);
                if (res.completed) {
                    String convId = isGroup ? "GRP:" + p.to : "DM:" + p.from;
                    String status = res.checksumValid ? "SHA-256 hợp lệ" : "CẢNH BÁO: Sai SHA-256!";
                    recordAndNotify(convId, formatLine(p.from,
                            "[Đã nhận tệp] " + res.fileName + " (" + status + ") -> " + res.savedFile.getPath()));
                }
            }
            case "ERROR" -> listener.onSystemNotice("[Lỗi Server] " + p.payload);
        }
    }

    private void recordAndNotify(String convId, String line) {
        conversations.computeIfAbsent(convId, k -> Collections.synchronizedList(new ArrayList<>())).add(line);
        try {
            offlineStorage.appendMessage(convId, line);
        } catch (Exception e) {
            listener.onSystemNotice("Lỗi lưu bản mã ngoại tuyến: " + e.getMessage());
        }
        listener.onMessageAppended(convId, line);
    }

    private String formatLine(String sender, String text) {
        return "[" + LocalTime.now().format(TIME_FMT) + "] " + sender + ": " + text;
    }

    public String getUsername() { return username; }
    public Map<String, String> getContactStatuses() { return contactStatuses; }
    public Map<String, String> getContactPublicKeys() { return contactPublicKeys; }
    public GroupManager getGroupManager() { return groupManager; }
    public List<String> getHistory(String convId) {
        return conversations.getOrDefault(convId, Collections.emptyList());
    }

    public String getMyFingerprint() throws Exception {
        return CryptoManager.getKeyFingerprint(myPublicKeyBase64);
    }

    public String getPeerFingerprint(String peer) throws Exception {
        return CryptoManager.getKeyFingerprint(contactPublicKeys.get(peer));
    }

    public void disconnect() {
        try {
            if (socket != null) socket.close();
        } catch (Exception ignored) {}
    }
}
