package protocol;

import javax.net.ssl.*;
import java.io.File;
import java.io.FileInputStream;
import java.nio.file.Path;
import java.security.KeyStore;

public class SslHelper {
    public static final String KEYSTORE_PATH = "certs/server.jks";
    public static final String KEYSTORE_PASS = "changeit";

    public static void ensureKeystoreExists() throws Exception {
        File ksFile = new File(KEYSTORE_PATH);
        if (ksFile.exists()) return;

        File parent = ksFile.getParentFile();
        if (parent != null && !parent.exists()) {
            parent.mkdirs();
        }

        boolean isWin = System.getProperty("os.name").toLowerCase().contains("win");
        Path keytoolPath = Path.of(System.getProperty("java.home"), "bin", isWin ? "keytool.exe" : "keytool");

        ProcessBuilder pb = new ProcessBuilder(
                keytoolPath.toString(),
                "-genkeypair",
                "-alias", "e2eechat",
                "-keyalg", "RSA",
                "-keysize", "2048",
                "-storetype", "PKCS12",
                "-keystore", KEYSTORE_PATH,
                "-validity", "365",
                "-storepass", KEYSTORE_PASS,
                "-keypass", KEYSTORE_PASS,
                "-dname", "CN=localhost, OU=HUTECH, O=Nhom07, L=HCM, C=VN"
        );
        pb.inheritIO();
        Process proc = pb.start();
        int exit = proc.waitFor();
        if (exit != 0) {
            throw new IllegalStateException("Không thể tự sinh chứng chỉ TLS bằng keytool (exit=" + exit + ")");
        }
        System.out.println("[SSL] Đã tự động khởi tạo chứng chỉ tự ký tại: " + KEYSTORE_PATH);
    }

    public static SSLServerSocket createServerSocket(int port) throws Exception {
        ensureKeystoreExists();
        KeyStore ks = KeyStore.getInstance("PKCS12");
        try (FileInputStream fis = new FileInputStream(KEYSTORE_PATH)) {
            ks.load(fis, KEYSTORE_PASS.toCharArray());
        }

        KeyManagerFactory kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        kmf.init(ks, KEYSTORE_PASS.toCharArray());

        SSLContext ctx = SSLContext.getInstance("TLS");
        ctx.init(kmf.getKeyManagers(), null, null);

        SSLServerSocketFactory factory = ctx.getServerSocketFactory();
        SSLServerSocket serverSocket = (SSLServerSocket) factory.createServerSocket(port);
        serverSocket.setEnabledProtocols(new String[]{"TLSv1.3", "TLSv1.2"});
        return serverSocket;
    }

    public static SSLSocket createClientSocket(String host, int port) throws Exception {
        KeyStore ts = KeyStore.getInstance("PKCS12");
        try (FileInputStream fis = new FileInputStream(KEYSTORE_PATH)) {
            ts.load(fis, KEYSTORE_PASS.toCharArray());
        }

        TrustManagerFactory tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        tmf.init(ts);

        SSLContext ctx = SSLContext.getInstance("TLS");
        ctx.init(null, tmf.getTrustManagers(), null);

        SSLSocketFactory factory = ctx.getSocketFactory();
        SSLSocket socket = (SSLSocket) factory.createSocket(host, port);
        socket.setEnabledProtocols(new String[]{"TLSv1.3", "TLSv1.2"});
        socket.startHandshake();
        return socket;
    }
}
