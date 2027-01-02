package client;

import crypto.CryptoManager;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.*;

public class OfflineStorage {
    private final Path historyFile;
    private final SecretKey localKey;

    public OfflineStorage(String username, SecretKey localKey) throws Exception {
        Path dir = Path.of("client_data");
        Files.createDirectories(dir);
        this.historyFile = dir.resolve(username + "_history.enc");
        this.localKey = localKey;
    }

    // Lưu từng dòng lịch sử dưới dạng bản mã AES-256-GCM xuống ổ cứng
    public synchronized void appendMessage(String conversationId, String formattedLine) throws Exception {
        String plainRecord = conversationId + "\t" + formattedLine;
        String encryptedLine = CryptoManager.encryptAesText(plainRecord, localKey);
        Files.writeString(
                historyFile,
                encryptedLine + System.lineSeparator(),
                StandardCharsets.UTF_8,
                StandardOpenOption.CREATE,
                StandardOpenOption.APPEND
        );
    }

    public synchronized Map<String, List<String>> loadAllHistory() throws Exception {
        Map<String, List<String>> history = new LinkedHashMap<>();
        if (!Files.exists(historyFile)) return history;

        List<String> encryptedLines = Files.readAllLines(historyFile, StandardCharsets.UTF_8);
        for (String encLine : encryptedLines) {
            if (encLine.isBlank()) continue;
            String plain = CryptoManager.decryptAesText(encLine.trim(), localKey);
            int tabIdx = plain.indexOf('\t');
            if (tabIdx > 0) {
                String convId = plain.substring(0, tabIdx);
                String msg = plain.substring(tabIdx + 1);
                history.computeIfAbsent(convId, k -> new ArrayList<>()).add(msg);
            }
        }
        return history;
    }
}
