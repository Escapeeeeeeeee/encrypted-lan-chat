package chat.crypto;

import org.bouncycastle.jce.provider.BouncyCastleProvider;

import javax.crypto.Cipher;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.Key;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.Provider;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;

import static java.nio.charset.StandardCharsets.US_ASCII;
import static java.nio.file.StandardOpenOption.CREATE_NEW;

/** 本地演示密钥。每种模式独立保存，加载操作不生成或覆盖文件。 */
public record DemoKeys(Mode mode, KeyPair encryption, KeyPair signing) {
    private static final Provider BC = new BouncyCastleProvider();

    public enum Mode {
        RSA, ECC;

        Cipher cipher() throws GeneralSecurityException {
            return this == RSA ? Cipher.getInstance("RSA/ECB/PKCS1Padding") : Cipher.getInstance("ECIES", BC);
        }
    }

    public static DemoKeys generate(Path root, Mode mode) throws IOException, GeneralSecurityException {
        Path dir = root.resolve(mode.name());
        Files.createDirectories(root);
        if (Files.exists(dir)) {
            throw new IOException("演示密钥目录已存在，请选择加载或使用新的工作目录");
        }
        KeyPairGenerator generator = mode == Mode.RSA
                ? KeyPairGenerator.getInstance("RSA") : KeyPairGenerator.getInstance("EC", BC);
        generator.initialize(mode == Mode.RSA ? 2048 : 256);
        KeyPairGenerator signer = KeyPairGenerator.getInstance("DSA");
        signer.initialize(2048);
        DemoKeys keys = new DemoKeys(mode, generator.generateKeyPair(), signer.generateKeyPair());

        // 并发生成时仅第一次创建目录的进程可以写入。
        Files.createDirectory(dir);
        save(dir, "encryption", keys.encryption());
        save(dir, "signing", keys.signing());
        return keys;
    }

    private static void save(Path dir, String purpose, KeyPair pair) throws IOException {
        writePem(dir.resolve(purpose + "-public.pem"), "PUBLIC", pair.getPublic());
        writePem(dir.resolve(purpose + "-private.pem"), "PRIVATE", pair.getPrivate());
    }

    private static void writePem(Path file, String type, Key key) throws IOException {
        String body = Base64.getMimeEncoder(64, new byte[]{'\n'}).encodeToString(key.getEncoded());
        Files.writeString(file, "-----BEGIN " + type + " KEY-----\n" + body
                + "\n-----END " + type + " KEY-----\n", US_ASCII, CREATE_NEW);
    }

    public static DemoKeys load(Path root, Mode mode) throws IOException, GeneralSecurityException {
        Path dir = root.resolve(mode.name());
        KeyFactory factory = mode == Mode.RSA
                ? KeyFactory.getInstance("RSA") : KeyFactory.getInstance("EC", BC);
        return new DemoKeys(mode, readPair(dir, "encryption", factory),
                readPair(dir, "signing", KeyFactory.getInstance("DSA")));
    }

    private static KeyPair readPair(Path dir, String purpose, KeyFactory factory)
            throws IOException, GeneralSecurityException {
        var pub = new X509EncodedKeySpec(readPem(dir.resolve(purpose + "-public.pem"), "PUBLIC"));
        var pri = new PKCS8EncodedKeySpec(readPem(dir.resolve(purpose + "-private.pem"), "PRIVATE"));
        return new KeyPair(factory.generatePublic(pub), factory.generatePrivate(pri));
    }

    private static byte[] readPem(Path file, String type) throws IOException {
        String pem = Files.readString(file, US_ASCII).strip();
        String header = "-----BEGIN " + type + " KEY-----";
        String footer = "-----END " + type + " KEY-----";
        if (!pem.startsWith(header) || !pem.endsWith(footer)) {
            throw new IOException("PEM 文件格式错误");
        }
        String body = pem.substring(header.length(), pem.length() - footer.length());
        return Base64.getDecoder().decode(body.replaceAll("\\s+", ""));
    }
}
