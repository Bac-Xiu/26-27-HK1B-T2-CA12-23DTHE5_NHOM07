package feature;

import crypto.CryptoManager;

import javax.crypto.SecretKey;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

public class GroupManager {
    private final Map<String, SecretKey> groupKeys = new ConcurrentHashMap<>();
    private final Map<String, List<String>> groupMembers = new ConcurrentHashMap<>();

    public SecretKey createGroup(String groupId, List<String> members) throws Exception {
        SecretKey key = CryptoManager.generateAesKey();
        groupKeys.put(groupId, key);
        groupMembers.put(groupId, new ArrayList<>(members));
        return key;
    }

    public void setGroupMembers(String groupId, List<String> members) {
        groupMembers.put(groupId, new ArrayList<>(members));
    }

    public List<String> getGroupMembers(String groupId) {
        return groupMembers.getOrDefault(groupId, Collections.emptyList());
    }

    public Set<String> getAllGroupIds() {
        return groupKeys.keySet();
    }

    public void storeGroupKey(String groupId, SecretKey key) {
        groupKeys.put(groupId, key);
    }

    public SecretKey getGroupKey(String groupId) {
        return groupKeys.get(groupId);
    }

    public void removeGroupLocally(String groupId) {
        groupKeys.remove(groupId);
        groupMembers.remove(groupId);
    }

    // Mã hóa khóa nhóm (AES) bằng Public Key RSA của từng thành viên
    public Map<String, String> wrapGroupKeyForMembers(
            SecretKey groupKey,
            List<String> members,
            Map<String, String> publicKeyMap
    ) throws Exception {
        Map<String, String> wrapped = new LinkedHashMap<>();
        byte[] rawKey = groupKey.getEncoded();
        for (String member : members) {
            String pubB64 = publicKeyMap.get(member);
            if (pubB64 != null && !pubB64.isEmpty()) {
                PublicKey pub = CryptoManager.decodePublicKey(pubB64);
                wrapped.put(member, CryptoManager.encryptRsa(rawKey, pub));
            }
        }
        return wrapped;
    }

    public SecretKey unwrapGroupKey(String encryptedKeyBase64, PrivateKey myPrivateKey) throws Exception {
        byte[] rawKey = CryptoManager.decryptRsa(encryptedKeyBase64, myPrivateKey);
        return CryptoManager.decodeAesKey(Base64.getEncoder().encodeToString(rawKey));
    }

    // Xoay vòng khóa nhóm mới khi xóa thành viên để ngăn thành viên cũ giải mã tin nhắn mới
    public SecretKey rotateGroupKey(String groupId, String removedMember) throws Exception {
        List<String> updated = new ArrayList<>(getGroupMembers(groupId));
        updated.remove(removedMember);
        SecretKey newKey = CryptoManager.generateAesKey();
        groupKeys.put(groupId, newKey);
        groupMembers.put(groupId, updated);
        return newKey;
    }
}
