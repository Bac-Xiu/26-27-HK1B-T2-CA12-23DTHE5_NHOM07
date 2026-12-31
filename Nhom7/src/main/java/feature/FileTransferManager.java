package feature;

import crypto.CryptoManager;
import protocol.JsonUtil;
import protocol.Packet;

import javax.crypto.SecretKey;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

public class FileTransferManager {
    public static final int CHUNK_SIZE = 65536; // 64KB mỗi phân đoạn

    public static class FileReceiveResult {
        public final boolean completed;
        public final File savedFile;
        public final String fileName;
        public final boolean checksumValid;
        public final int receivedChunks;
        public final int totalChunks;

        public FileReceiveResult(boolean completed, File savedFile, String fileName,
                                 boolean checksumValid, int receivedChunks, int totalChunks) {
            this.completed = completed;
            this.savedFile = savedFile;
            this.fileName = fileName;
            this.checksumValid = checksumValid;
            this.receivedChunks = receivedChunks;
            this.totalChunks = totalChunks;
        }
    }

    private static class IncomingFileBuffer {
        final String fileName;
        final int totalChunks;
        final String expectedChecksum;
        final String encKey;
        final boolean isGroup;
        final String groupId;
        final String[] chunks;
        int receivedCount = 0;

        IncomingFileBuffer(String fileName, int totalChunks, String expectedChecksum,
                           String encKey, boolean isGroup, String groupId) {
            this.fileName = fileName;
            this.totalChunks = totalChunks;
            this.expectedChecksum = expectedChecksum;
            this.encKey = encKey;
            this.isGroup = isGroup;
            this.groupId = groupId;
            this.chunks = new String[totalChunks];
        }
    }

    private final Map<String, IncomingFileBuffer> buffers = new ConcurrentHashMap<>();

    public static List<Packet> prepareEncryptedFilePackets(
            String from,
            String to,
            boolean isGroup,
            File file,
            PublicKey peerPublicKey,
            SecretKey groupKey
    ) throws Exception {
        byte[] rawBytes = Files.readAllBytes(file.toPath());
        String checksum = CryptoManager.sha256Hex(rawBytes);

        SecretKey aesKey = isGroup ? groupKey : CryptoManager.generateAesKey();
        String encryptedFileBase64 = CryptoManager.encryptAes(rawBytes, aesKey);
        String wrappedKey = isGroup ? "" : CryptoManager.encryptRsa(aesKey.getEncoded(), peerPublicKey);

        String fileId = UUID.randomUUID().toString();
        int totalChunks = Math.max(1, (int) Math.ceil((double) encryptedFileBase64.length() / CHUNK_SIZE));
        List<Packet> packets = new ArrayList<>();

        for (int i = 0; i < totalChunks; i++) {
            int start = i * CHUNK_SIZE;
            int end = Math.min(start + CHUNK_SIZE, encryptedFileBase64.length());
            String chunkData = encryptedFileBase64.substring(start, end);

            Map<String, String> metaMap = new LinkedHashMap<>();
            metaMap.put("fileId", fileId);
            metaMap.put("fileName", file.getName());
            metaMap.put("chunkIndex", String.valueOf(i));
            metaMap.put("totalChunks", String.valueOf(totalChunks));
            metaMap.put("checksum", checksum);
            metaMap.put("isGroup", String.valueOf(isGroup));

            Packet p = new Packet("FILE_CHUNK", from, to, chunkData);
            p.key = wrappedKey;
            p.meta = JsonUtil.toJson(metaMap);
            packets.add(p);
        }
        return packets;
    }

    public FileReceiveResult handleIncomingChunk(
            Packet p,
            String myUsername,
            PrivateKey myPrivateKey,
            GroupManager groupManager
    ) throws Exception {
        Map<String, String> meta = JsonUtil.fromJson(p.meta);
        String fileId = meta.get("fileId");
        String fileName = meta.get("fileName");
        int chunkIndex = Integer.parseInt(meta.get("chunkIndex"));
        int totalChunks = Integer.parseInt(meta.get("totalChunks"));
        String expectedChecksum = meta.get("checksum");
        boolean isGroup = "true".equals(meta.get("isGroup"));

        IncomingFileBuffer buf = buffers.computeIfAbsent(fileId,
                k -> new IncomingFileBuffer(fileName, totalChunks, expectedChecksum, p.key, isGroup, p.to));

        synchronized (buf) {
            if (buf.chunks[chunkIndex] == null) {
                buf.chunks[chunkIndex] = p.payload;
                buf.receivedCount++;
            }
            if (buf.receivedCount < buf.totalChunks) {
                return new FileReceiveResult(false, null, fileName, false, buf.receivedCount, buf.totalChunks);
            }
        }

        buffers.remove(fileId);
        StringBuilder fullCipher = new StringBuilder();
        for (String part : buf.chunks) fullCipher.append(part);

        SecretKey aesKey;
        if (buf.isGroup) {
            aesKey = groupManager.getGroupKey(buf.groupId);
            if (aesKey == null) throw new IllegalStateException("Không có khóa giải mã nhóm " + buf.groupId);
        } else {
            byte[] rawAes = CryptoManager.decryptRsa(buf.encKey, myPrivateKey);
            aesKey = CryptoManager.decodeAesKey(Base64.getEncoder().encodeToString(rawAes));
        }

        byte[] decryptedBytes = CryptoManager.decryptAes(fullCipher.toString(), aesKey);
        String actualChecksum = CryptoManager.sha256Hex(decryptedBytes);
        boolean valid = actualChecksum.equalsIgnoreCase(buf.expectedChecksum);

        Path outDir = Path.of("received_files", myUsername);
        Files.createDirectories(outDir);
        Path outPath = outDir.resolve(System.currentTimeMillis() + "_" + buf.fileName);
        Files.write(outPath, decryptedBytes);

        return new FileReceiveResult(true, outPath.toFile(), buf.fileName, valid, totalChunks, totalChunks);
    }
}
