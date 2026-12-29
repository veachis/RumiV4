package gg.vape.kazimhook;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.zip.Deflater;
import java.util.zip.DeflaterOutputStream;
import java.util.zip.InflaterInputStream;
import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Encodes and decodes KazimHook share codes.
 *
 * <p>Wire format (all bytes after the textual prefix):
 * {@code version(1) | flags(1) | salt(16) | iv(12) | AES-GCM ciphertext+tag},
 * Base64 (URL-safe, no padding). The plaintext is the UTF-8 JSON profile
 * document, deflate-compressed when flag bit 0 is set.</p>
 *
 * <p>Version 1 uses AES-256-GCM with a key derived through
 * PBKDF2WithHmacSHA256; version 2 is the AES-128-GCM fallback for JVMs whose
 * JCE policy files still cap symmetric key length at 128 bits.</p>
 */
public final class KazimHookShareCode {
    /** Textual prefix every shared configuration starts with. */
    public static final String PREFIX = "KAZIMHOOK_XX_";
    /** Lenient prefix accepted by {@link #decode(String)}. */
    private static final String ACCEPTED_PREFIX = "KAZIMHOOK_";

    private static final byte VERSION_AES_256 = 1;
    private static final byte VERSION_AES_128 = 2;
    private static final int FLAG_DEFLATED = 1;

    private static final String APP_SECRET =
            "kazimhook::profile-share::v1::7d41a9c6e05b48f2aa1e6c3d9184b7f0";

    private static final int SALT_LENGTH = 16;
    private static final int IV_LENGTH = 12;
    private static final int GCM_TAG_BITS = 128;
    private static final int PBKDF2_ITERATIONS = 60000;
    private static final int KEY_BITS_STRONG = 256;
    private static final int KEY_BITS_FALLBACK = 128;
    private static final int HEADER_LENGTH = 2 + SALT_LENGTH + IV_LENGTH;

    private static final SecureRandom RANDOM = new SecureRandom();

    private KazimHookShareCode() {
    }

    /** True when the trimmed text starts with a share-code prefix. */
    public static boolean looksLikeCode(String text) {
        if (text == null) {
            return false;
        }
        String trimmed = text.trim().toUpperCase(java.util.Locale.ROOT);
        return trimmed.startsWith(PREFIX) || trimmed.startsWith(ACCEPTED_PREFIX);
    }

    public static String encode(String json) {
        return encode(json, null);
    }

    /**
     * Encrypts {@code json} into a share code.
     *
     * @param password optional user passphrase; {@code null}/empty uses the
     *                 built-in application secret so the code can be imported
     *                 without typing a password
     */
    public static String encode(String json, String password) {
        if (json == null) {
            throw new IllegalArgumentException("nothing to encode");
        }
        char[] secret = resolveSecret(password);
        byte[] salt = new byte[SALT_LENGTH];
        byte[] iv = new byte[IV_LENGTH];
        RANDOM.nextBytes(salt);
        RANDOM.nextBytes(iv);

        byte[] plaintext = json.getBytes(StandardCharsets.UTF_8);
        byte[] compressed = deflate(plaintext);
        int flags = 0;
        byte[] payload = plaintext;
        if (compressed.length < plaintext.length) {
            payload = compressed;
            flags |= FLAG_DEFLATED;
        }

        byte version = VERSION_AES_256;
        byte[] ciphertext;
        try {
            ciphertext = encrypt(payload, deriveKey(secret, salt, KEY_BITS_STRONG), iv);
        }
        catch (GeneralSecurityException strongUnsupported) {
            version = VERSION_AES_128;
            try {
                ciphertext = encrypt(payload, deriveKey(secret, salt, KEY_BITS_FALLBACK), iv);
            }
            catch (GeneralSecurityException fallbackUnsupported) {
                throw new IllegalStateException("no usable AES/GCM implementation", fallbackUnsupported);
            }
        }

        byte[] out = new byte[HEADER_LENGTH + ciphertext.length];
        out[0] = version;
        out[1] = (byte) flags;
        System.arraycopy(salt, 0, out, 2, SALT_LENGTH);
        System.arraycopy(iv, 0, out, 2 + SALT_LENGTH, IV_LENGTH);
        System.arraycopy(ciphertext, 0, out, HEADER_LENGTH, ciphertext.length);
        return PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(out);
    }

    public static String decode(String code) {
        return decode(code, null);
    }

    /**
     * Decrypts a share code back into the JSON document.
     *
     * @throws IllegalArgumentException when the text is not a share code, the
     *                                  format version is unknown, the payload
     *                                  is truncated, or authentication fails
     */
    public static String decode(String code, String password) {
        if (code == null) {
            throw new IllegalArgumentException("empty share code");
        }
        String trimmed = code.trim();
        String upper = trimmed.toUpperCase(java.util.Locale.ROOT);
        if (upper.startsWith(PREFIX)) {
            trimmed = trimmed.substring(PREFIX.length());
        }
        else if (upper.startsWith(ACCEPTED_PREFIX)) {
            trimmed = trimmed.substring(ACCEPTED_PREFIX.length());
        }
        else {
            throw new IllegalArgumentException("this is not a KazimHook share code");
        }
        trimmed = trimmed.replaceAll("\\s+", "");
        if (trimmed.isEmpty()) {
            throw new IllegalArgumentException("share code is empty");
        }

        byte[] raw;
        try {
            raw = Base64.getUrlDecoder().decode(trimmed);
        }
        catch (IllegalArgumentException malformed) {
            throw new IllegalArgumentException("share code is not valid Base64");
        }
        if (raw.length <= HEADER_LENGTH) {
            throw new IllegalArgumentException("share code is truncated");
        }

        byte version = raw[0];
        int flags = raw[1] & 0xff;
        byte[] salt = new byte[SALT_LENGTH];
        byte[] iv = new byte[IV_LENGTH];
        System.arraycopy(raw, 2, salt, 0, SALT_LENGTH);
        System.arraycopy(raw, 2 + SALT_LENGTH, iv, 0, IV_LENGTH);
        byte[] ciphertext = new byte[raw.length - HEADER_LENGTH];
        System.arraycopy(raw, HEADER_LENGTH, ciphertext, 0, ciphertext.length);

        int keyBits;
        if (version == VERSION_AES_256) {
            keyBits = KEY_BITS_STRONG;
        }
        else if (version == VERSION_AES_128) {
            keyBits = KEY_BITS_FALLBACK;
        }
        else {
            throw new IllegalArgumentException("unsupported share code version " + (version & 0xff));
        }

        byte[] plaintext;
        try {
            plaintext = decrypt(ciphertext, deriveKey(resolveSecret(password), salt, keyBits), iv);
        }
        catch (GeneralSecurityException failure) {
            throw new IllegalArgumentException("share code could not be decrypted (damaged or wrong password)");
        }
        if ((flags & FLAG_DEFLATED) != 0) {
            plaintext = inflate(plaintext);
        }
        return new String(plaintext, StandardCharsets.UTF_8);
    }

    private static char[] resolveSecret(String password) {
        if (password == null || password.trim().isEmpty()) {
            return APP_SECRET.toCharArray();
        }
        return password.toCharArray();
    }

    private static SecretKey deriveKey(char[] secret, byte[] salt, int keyBits)
            throws GeneralSecurityException {
        SecretKeyFactory factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256");
        PBEKeySpec spec = new PBEKeySpec(secret, salt, PBKDF2_ITERATIONS, keyBits);
        try {
            return new SecretKeySpec(factory.generateSecret(spec).getEncoded(), "AES");
        }
        finally {
            spec.clearPassword();
        }
    }

    private static byte[] encrypt(byte[] plaintext, SecretKey key, byte[] iv)
            throws GeneralSecurityException {
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(GCM_TAG_BITS, iv));
        return cipher.doFinal(plaintext);
    }

    private static byte[] decrypt(byte[] ciphertext, SecretKey key, byte[] iv)
            throws GeneralSecurityException {
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(GCM_TAG_BITS, iv));
        return cipher.doFinal(ciphertext);
    }

    private static byte[] deflate(byte[] input) {
        try {
            ByteArrayOutputStream buffer = new ByteArrayOutputStream(Math.max(64, input.length / 2));
            Deflater deflater = new Deflater(Deflater.BEST_COMPRESSION);
            DeflaterOutputStream stream = new DeflaterOutputStream(buffer, deflater);
            stream.write(input);
            stream.finish();
            deflater.end();
            return buffer.toByteArray();
        }
        catch (Exception error) {
            return input;
        }
    }

    private static byte[] inflate(byte[] input) {
        try {
            InflaterInputStream stream = new InflaterInputStream(new ByteArrayInputStream(input));
            ByteArrayOutputStream buffer = new ByteArrayOutputStream(Math.max(64, input.length * 2));
            byte[] chunk = new byte[8192];
            int read;
            while ((read = stream.read(chunk)) > 0) {
                buffer.write(chunk, 0, read);
            }
            return buffer.toByteArray();
        }
        catch (Exception error) {
            throw new IllegalArgumentException("share code payload is damaged");
        }
    }
}
