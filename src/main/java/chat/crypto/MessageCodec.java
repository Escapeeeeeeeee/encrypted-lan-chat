package chat.crypto;

import javax.crypto.Cipher;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.Signature;
import java.util.Base64;

import static java.nio.charset.StandardCharsets.UTF_8;

/** 服务端原样转发一行文本，只有客户端处理消息体、摘要和签名。 */
public final class MessageCodec {
    private static final String PLAIN = "*Plain*";
    private static final String ENCRYPTED = "*Encoded_with_";
    private static final String HASH = "SHA256:";
    private static final String SIGNATURE = "DSA_sign:";

    private MessageCodec() {}

    public enum Check {
        ABSENT, UNCHECKED, PASSED, FAILED
    }

    public record Decoded(String text, Check digest, Check signature) {}

    // 协议保留字或换行按单行 Base64 传输，仍然属于明文。
    public static String plain(String text) {
        if (text.startsWith("/") || text.startsWith("*") || text.contains(SIGNATURE)
                || text.contains("\r") || text.contains("\n")) {
            return PLAIN + Base64.getEncoder().encodeToString(text.getBytes(UTF_8));
        }
        return text;
    }

    public static String encrypt(String text, DemoKeys keys) throws GeneralSecurityException {
        byte[] data = text.getBytes(UTF_8);
        if (data.length > 116) {
            throw new IllegalArgumentException("加密演示限 116 个 UTF-8 字节");
        }
        Cipher cipher = keys.mode().cipher();
        cipher.init(Cipher.ENCRYPT_MODE, keys.encryption().getPublic());
        return ENCRYPTED + keys.mode() + "*" + Base64.getEncoder().encodeToString(cipher.doFinal(data))
                + HASH + digest(data);
    }

    public static String sign(String body, DemoKeys keys) throws GeneralSecurityException {
        Signature signature = Signature.getInstance("SHA256withDSA");
        signature.initSign(keys.signing().getPrivate());
        signature.update(body.getBytes(UTF_8));
        return body + SIGNATURE + Base64.getEncoder().encodeToString(signature.sign());
    }

    public static Decoded decode(String frame, DemoKeys keys) throws GeneralSecurityException {
        String[] parts = frame.split(SIGNATURE, 2);
        String body = parts[0];
        Check signature = Check.ABSENT;
        if (parts.length == 2) {
            signature = keys == null ? Check.UNCHECKED : verify(body, parts[1], keys);
        }
        if (body.startsWith(ENCRYPTED)) {
            if (keys == null || !body.startsWith(ENCRYPTED + keys.mode() + "*")) {
                throw new IllegalArgumentException("请加载匹配的演示密钥");
            }
            String[] fields = body.substring(ENCRYPTED.length() + keys.mode().name().length() + 1)
                    .split(HASH, 2);
            if (fields.length != 2) {
                throw new IllegalArgumentException("消息缺少摘要");
            }
            Cipher cipher = keys.mode().cipher();
            cipher.init(Cipher.DECRYPT_MODE, keys.encryption().getPrivate());
            byte[] decoded = cipher.doFinal(Base64.getDecoder().decode(fields[0]));
            Check digest = digest(decoded).equals(fields[1]) ? Check.PASSED : Check.FAILED;
            return new Decoded(new String(decoded, UTF_8), digest, signature);
        }
        String text = body.startsWith(PLAIN)
                ? new String(Base64.getDecoder().decode(body.substring(PLAIN.length())), UTF_8) : body;
        return new Decoded(text, Check.ABSENT, signature);
    }

    private static String digest(byte[] data) throws GeneralSecurityException {
        return Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-256").digest(data));
    }

    private static Check verify(String body, String encoded, DemoKeys keys) throws GeneralSecurityException {
        Signature verifier = Signature.getInstance("SHA256withDSA");
        verifier.initVerify(keys.signing().getPublic());
        verifier.update(body.getBytes(UTF_8));
        return verifier.verify(Base64.getDecoder().decode(encoded)) ? Check.PASSED : Check.FAILED;
    }
}
