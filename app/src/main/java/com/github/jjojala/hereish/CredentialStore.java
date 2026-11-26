// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Jari Ojala (jari.ojala@iki.fi)

package com.github.jjojala.hereish;

import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;

import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.util.Arrays;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/** Encrypts NTRIP credentials with an app-specific Android Keystore key. */
final class CredentialStore {
    private static final String ALIAS = "ntrip_credentials";
    private static final Object LOCK = new Object();
    private final SharedPreferences prefs;

    CredentialStore(SharedPreferences prefs) {
        this.prefs = prefs;
    }

    String[] load(String prefix) {
        synchronized (LOCK) {
            String userKey = prefix + "user";
            String passwordKey = prefix + "password";
            if (prefs.contains(userKey) || prefs.contains(passwordKey)) {
                save(prefix, prefs.getString(userKey, ""), prefs.getString(passwordKey, ""),
                        prefs.edit());
            }
            return new String[]{decrypt(userKey), decrypt(passwordKey)};
        }
    }

    void save(String prefix, String user, String password, SharedPreferences.Editor editor) {
        synchronized (LOCK) {
            String userKey = prefix + "user";
            String passwordKey = prefix + "password";
            editor.putString(userKey + "_encrypted", encrypt(userKey, user))
                    .putString(passwordKey + "_encrypted", encrypt(passwordKey, password))
                    .remove(userKey).remove(passwordKey);
            if (!editor.commit()) {
                throw new IllegalStateException("Could not save NTRIP credentials");
            }
        }
    }

    private String encrypt(String name, String value) {
        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, key());
            cipher.updateAAD(name.getBytes(StandardCharsets.UTF_8));
            byte[] encrypted = cipher.doFinal((value == null ? "" : value)
                    .getBytes(StandardCharsets.UTF_8));
            byte[] iv = cipher.getIV();
            byte[] result = Arrays.copyOf(iv, iv.length + encrypted.length);
            System.arraycopy(encrypted, 0, result, iv.length, encrypted.length);
            return Base64.encodeToString(result, Base64.NO_WRAP);
        } catch (Exception e) {
            throw new IllegalStateException("Could not protect NTRIP credentials", e);
        }
    }

    private String decrypt(String name) {
        String encoded = prefs.getString(name + "_encrypted", null);
        if (encoded == null) return "";
        try {
            byte[] data = Base64.decode(encoded, Base64.NO_WRAP);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, key(),
                    new GCMParameterSpec(128, Arrays.copyOfRange(data, 0, 12)));
            cipher.updateAAD(name.getBytes(StandardCharsets.UTF_8));
            return new String(cipher.doFinal(data, 12, data.length - 12), StandardCharsets.UTF_8);
        } catch (Exception e) {
            throw new IllegalStateException("Could not read NTRIP credentials", e);
        }
    }

    private static SecretKey key() throws Exception {
        KeyStore store = KeyStore.getInstance("AndroidKeyStore");
        store.load(null);
        SecretKey existing = (SecretKey) store.getKey(ALIAS, null);
        if (existing != null) return existing;
        KeyGenerator generator = KeyGenerator.getInstance(
                KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        generator.init(new KeyGenParameterSpec.Builder(ALIAS,
                KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .build());
        return generator.generateKey();
    }
}
