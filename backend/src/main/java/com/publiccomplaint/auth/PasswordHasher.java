package com.publiccomplaint.auth;

import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import org.springframework.stereotype.Component;

/**
 * Password hashing and verification.
 *
 * <p>Passwords are never stored in plain text. Each password is hashed with
 * PBKDF2-HMAC-SHA256 and a fresh random salt. The stored text is
 * {@code base64(salt)$base64(derivedKey)} — the salt is not secret, but it makes
 * every hash unique, so two users with the same password do not share a hash.</p>
 *
 * <p>{@link #matches(String, String)} compares in constant time
 * ({@link MessageDigest#isEqual(byte[], byte[])}), so a wrong password cannot be
 * guessed from how long the comparison takes.</p>
 */
@Component
public class PasswordHasher {

    /** PBKDF2 work factor: high enough to be slow for an attacker, fast enough for one login. */
    private static final int ITERATIONS = 120_000;

    /** Length of the derived key in bits (32 bytes). */
    private static final int KEY_BITS = 256;

    /** Length of the random salt in bytes. */
    private static final int SALT_BYTES = 16;

    private static final String ALGORITHM = "PBKDF2WithHmacSHA256";

    /** Separates the salt from the derived key inside the stored text. */
    private static final String SEPARATOR = "$";

    /**
     * Hashes a plain-text password with a new random salt.
     *
     * @return {@code base64(salt)$base64(derivedKey)}, ready to store
     */
    public String hash(String password) {
        try {
            byte[] salt = new byte[SALT_BYTES];
            SecureRandom.getInstanceStrong().nextBytes(salt);
            return encode(salt, deriveKey(password, salt));
        } catch (Exception error) {
            // Never fall back to a weaker scheme or to plain text.
            throw new IllegalStateException("Unable to hash password", error);
        }
    }

    /**
     * Checks a plain-text password against a stored hash.
     *
     * @return {@code true} only when the password reproduces the stored key;
     *         a malformed stored value is treated as "does not match"
     */
    public boolean matches(String password, String storedHash) {
        try {
            String[] parts = storedHash.split("\\" + SEPARATOR, -1);
            if (parts.length != 2) {
                return false;
            }
            byte[] salt = Base64.getDecoder().decode(parts[0]);
            byte[] expectedKey = Base64.getDecoder().decode(parts[1]);
            byte[] actualKey = deriveKey(password, salt);
            return MessageDigest.isEqual(expectedKey, actualKey);
        } catch (Exception error) {
            // Unreadable stored hash (corrupt row, bad base64): refuse the login.
            return false;
        }
    }

    private byte[] deriveKey(String password, byte[] salt) throws Exception {
        PBEKeySpec keySpec = new PBEKeySpec(password.toCharArray(), salt, ITERATIONS, KEY_BITS);
        try {
            return SecretKeyFactory.getInstance(ALGORITHM).generateSecret(keySpec).getEncoded();
        } finally {
            keySpec.clearPassword();
        }
    }

    private String encode(byte[] salt, byte[] derivedKey) {
        Base64.Encoder encoder = Base64.getEncoder();
        return encoder.encodeToString(salt) + SEPARATOR + encoder.encodeToString(derivedKey);
    }
}
