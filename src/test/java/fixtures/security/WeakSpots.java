package fixtures.security;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.Random;
import javax.crypto.Cipher;
import javax.crypto.spec.SecretKeySpec;

/** Code with each weak pattern once, and a safe variant of each. */
public class WeakSpots {

    static final String PASSWORD = "fixture-secret-9f3a";

    public Cipher weakCipher() throws Exception {
        return Cipher.getInstance("DES/ECB/PKCS5Padding");
    }

    public Cipher strongCipher() throws Exception {
        return Cipher.getInstance("AES/GCM/NoPadding");
    }

    public Cipher unknownCipher(String transformation) throws Exception {
        return Cipher.getInstance(transformation);
    }

    public MessageDigest weakDigest() throws Exception {
        return MessageDigest.getInstance("MD5");
    }

    public int predictable() {
        return new Random().nextInt();
    }

    public SecretKeySpec fixedKey() {
        return new SecretKeySpec(PASSWORD.getBytes(StandardCharsets.UTF_8), "AES");
    }

    public Connection connect(String url) throws SQLException {
        return DriverManager.getConnection(url, "app", PASSWORD);
    }
}
