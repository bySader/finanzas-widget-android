package com.finanzas.widget;

import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;

import java.nio.charset.StandardCharsets;
import java.security.KeyStore;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/**
 * Hardware-backed symmetric AES-256-GCM vault using AndroidKeyStore (API 23+, zero external dependencies).
 * Protects OAuth/Firebase tokens, API keys, offline outbox, and sensitive cached financial JSON at rest.
 * Transparently migrates unencrypted values from v1.1.1 (strings without the "ENC1:" prefix).
 */
public final class SecureVault {

    private static final String KEYSTORE_PROVIDER = "AndroidKeyStore";
    private static final String KEY_ALIAS = "mis_finanzas_master_key";
    private static final String TRANSFORMATION = "AES/GCM/NoPadding";
    private static final String PREFIX = "ENC1:";
    private static final int GCM_TAG_BITS = 128;

    private SecureVault() {
    }

    private static synchronized SecretKey getOrCreateKey() throws Exception {
        KeyStore ks = KeyStore.getInstance(KEYSTORE_PROVIDER);
        ks.load(null);
        if (ks.containsAlias(KEY_ALIAS)) {
            KeyStore.Entry entry = ks.getEntry(KEY_ALIAS, null);
            if (entry instanceof KeyStore.SecretKeyEntry) {
                return ((KeyStore.SecretKeyEntry) entry).getSecretKey();
            }
        }
        KeyGenerator kg = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER);
        KeyGenParameterSpec spec = new KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build();
        kg.init(spec);
        return kg.generateKey();
    }

    public static String encrypt(String plain) {
        if (plain == null) return "";
        if (plain.isEmpty() || plain.startsWith(PREFIX)) return plain;
        try {
            SecretKey key = getOrCreateKey();
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.ENCRYPT_MODE, key);
            byte[] iv = cipher.getIV();
            byte[] cipherBytes = cipher.doFinal(plain.getBytes(StandardCharsets.UTF_8));
            String ivB64 = Base64.encodeToString(iv, Base64.NO_WRAP);
            String ctB64 = Base64.encodeToString(cipherBytes, Base64.NO_WRAP);
            return PREFIX + ivB64 + ":" + ctB64;
        } catch (Throwable ignored) {
            // Safe hardware fallback so older / broken vendor keystores never crash the app
            return plain;
        }
    }

    public static String decrypt(String stored) {
        if (stored == null) return "";
        if (stored.isEmpty() || !stored.startsWith(PREFIX)) {
            return stored;
        }
        try {
            String body = stored.substring(PREFIX.length());
            int sep = body.indexOf(':');
            if (sep <= 0 || sep >= body.length() - 1) {
                return "";
            }
            byte[] iv = Base64.decode(body.substring(0, sep), Base64.NO_WRAP);
            byte[] cipherBytes = Base64.decode(body.substring(sep + 1), Base64.NO_WRAP);
            SecretKey key = getOrCreateKey();
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            GCMParameterSpec spec = new GCMParameterSpec(GCM_TAG_BITS, iv);
            cipher.init(Cipher.DECRYPT_MODE, key, spec);
            byte[] plainBytes = cipher.doFinal(cipherBytes);
            return new String(plainBytes, StandardCharsets.UTF_8);
        } catch (Throwable ignored) {
            return "";
        }
    }
}
