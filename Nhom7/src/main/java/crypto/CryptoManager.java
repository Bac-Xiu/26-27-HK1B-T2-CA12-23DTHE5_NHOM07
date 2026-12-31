package crypto;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.*;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;
import java.util.List;

public class CryptoManager {
    private static final String RSA_TRANSFORMATION = "RSA/ECB/OAEPWithSHA-256AndMGF1Padding";
    private static final String AES_TRANSFORMATION = "AES/GCM/NoPadding";
    private static final int GCM_IV_LENGTH = 12;
    private static final int GCM_TAG_BITS = 128;

    public static KeyPair generateRsaKeyPair() throws Exception {
        KeyPairGenerator kpg = KeyPairGenerator.getInstance("RSA");
        kpg.initialize(2048, new SecureRandom());
        return kpg.generateKeyPair();
    }

    public static String encodeKey(Key key) {
        return Base64.getEncoder().encodeToString(key.getEncoded());
    }

    public static PublicKey decodePublicKey(String base64) throws Exception {
        byte[] bytes = Base64.getDecoder().decode(base64);
        return KeyFactory.getInstance("RSA").generatePublic(new X509EncodedKeySpec(bytes));
    }

    public static PrivateKey decodePrivateKey(String base64) throws Exception {
        byte[] bytes = Base64.getDecoder().decode(base64);
        return KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(bytes));
    }

    public static SecretKey generateAesKey() throws Exception {
        KeyGenerator kg = KeyGenerator.getInstance("AES");
        kg.init(256, new SecureRandom());
        return kg.generateKey();
    }

    public static SecretKey decodeAesKey(String base64) {
        byte[] bytes = Base64.getDecoder().decode(base64);
        return new SecretKeySpec(bytes, "AES");
    }

    public static String encryptAes(byte[] plainBytes, SecretKey key) throws Exception {
        byte[] iv = new byte[GCM_IV_LENGTH];
        new SecureRandom().nextBytes(iv);

        Cipher cipher = Cipher.getInstance(AES_TRANSFORMATION);
        cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(GCM_TAG_BITS, iv));
        byte[] cipherBytes = cipher.doFinal(plainBytes);

        byte[] combined = new byte[iv.length + cipherBytes.length];
        System.arraycopy(iv, 0, combined, 0, iv.length);
        System.arraycopy(cipherBytes, 0, combined, iv.length, cipherBytes.length);
        return Base64.getEncoder().encodeToString(combined);
    }

    public static byte[] decryptAes(String base64Cipher, SecretKey key) throws Exception {
        byte[] combined = Base64.getDecoder().decode(base64Cipher);
        byte[] iv = new byte[GCM_IV_LENGTH];
        byte[] cipherBytes = new byte[combined.length - GCM_IV_LENGTH];
        System.arraycopy(combined, 0, iv, 0, GCM_IV_LENGTH);
        System.arraycopy(combined, GCM_IV_LENGTH, cipherBytes, 0, cipherBytes.length);

        Cipher cipher = Cipher.getInstance(AES_TRANSFORMATION);
        cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(GCM_TAG_BITS, iv));
        return cipher.doFinal(cipherBytes);
    }

    public static String encryptAesText(String plainText, SecretKey key) throws Exception {
        return encryptAes(plainText.getBytes(StandardCharsets.UTF_8), key);
    }

    public static String decryptAesText(String base64Cipher, SecretKey key) throws Exception {
        return new String(decryptAes(base64Cipher, key), StandardCharsets.UTF_8);
    }

    public static String encryptRsa(byte[] data, PublicKey publicKey) throws Exception {
        Cipher cipher = Cipher.getInstance(RSA_TRANSFORMATION);
        cipher.init(Cipher.ENCRYPT_MODE, publicKey);
        return Base64.getEncoder().encodeToString(cipher.doFinal(data));
    }

    public static byte[] decryptRsa(String base64Cipher, PrivateKey privateKey) throws Exception {
        Cipher cipher = Cipher.getInstance(RSA_TRANSFORMATION);
        cipher.init(Cipher.DECRYPT_MODE, privateKey);
        return cipher.doFinal(Base64.getDecoder().decode(base64Cipher));
    }

    public static SecretKey deriveKeyFromPassword(String password, String saltStr) throws Exception {
        PBEKeySpec spec = new PBEKeySpec(
                password.toCharArray(),
                saltStr.getBytes(StandardCharsets.UTF_8),
                65536,
                256
        );
        SecretKeyFactory skf = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256");
        byte[] hash = skf.generateSecret(spec).getEncoded();
        return new SecretKeySpec(hash, "AES");
    }

    public static String hashPassword(String password, String salt) throws Exception {
        SecretKey derived = deriveKeyFromPassword(password, "AUTH_SALT_" + salt);
        return Base64.getEncoder().encodeToString(derived.getEncoded());
    }

    public static String sha256Hex(byte[] data) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        byte[] digest = md.digest(data);
        StringBuilder sb = new StringBuilder();
        for (byte b : digest) {
            sb.append(String.format("%02X", b));
        }
        return sb.toString();
    }

    // Tạo chuỗi vân tay khóa dạng XXXX:XXXX:... để người dùng đối chiếu trực tiếp chống MITM
    public static String getKeyFingerprint(String publicKeyBase64) throws Exception {
        if (publicKeyBase64 == null || publicKeyBase64.isEmpty()) return "Chưa có khóa";
        byte[] keyBytes = Base64.getDecoder().decode(publicKeyBase64);
        String hex = sha256Hex(keyBytes);
        StringBuilder formatted = new StringBuilder();
        for (int i = 0; i < hex.length(); i += 4) {
            if (i > 0) formatted.append(":");
            formatted.append(hex, i, Math.min(i + 4, hex.length()));
        }
        return formatted.toString();
    }

    // Lưu Private Key mã hóa bằng mật khẩu người dùng cục bộ tại máy Client
    public static KeyPair loadOrCreateLocalKeys(String username, String password) throws Exception {
        Path dir = Path.of("client_data");
        Files.createDirectories(dir);
        Path keyFile = dir.resolve(username + ".key");
        SecretKey localMasterKey = deriveKeyFromPassword(password, "LOCAL_KEY_" + username);

        if (Files.exists(keyFile)) {
            List<String> lines = Files.readAllLines(keyFile, StandardCharsets.UTF_8);
            PublicKey pub = decodePublicKey(lines.get(0).trim());
            String privBase64 = decryptAesText(lines.get(1).trim(), localMasterKey);
            PrivateKey priv = decodePrivateKey(privBase64);
            return new KeyPair(pub, priv);
        } else {
            KeyPair kp = generateRsaKeyPair();
            String pubB64 = encodeKey(kp.getPublic());
            String encPrivB64 = encryptAesText(encodeKey(kp.getPrivate()), localMasterKey);
            Files.write(keyFile, List.of(pubB64, encPrivB64), StandardCharsets.UTF_8);
            return kp;
        }
    }
}
