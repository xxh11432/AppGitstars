package cn.gitstars.app.network;

import android.content.Context;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.AtomicFile;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/** This file is excluded from both cloud backup and device transfer. */
public final class AndroidVault implements SessionVault {
    private static final String KEY = "gitstars.session.v1";
    private static final String PROVIDER = "AndroidKeyStore";
    private final AtomicFile file;
    private final byte[] origin;

    public AndroidVault(Context context, String origin) {
        this(new File(context.getNoBackupFilesDir(), "session.v1"), origin);
    }

    AndroidVault(File target, String origin) {
        this.file = new AtomicFile(target);
        this.origin = origin.getBytes(StandardCharsets.UTF_8);
    }

    private SecretKey key(boolean create) throws Exception {
        KeyStore store = KeyStore.getInstance(PROVIDER);
        store.load(null);
        SecretKey key = (SecretKey) store.getKey(KEY, null);
        if (key != null || !create) return key;
        KeyGenerator generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, PROVIDER);
        generator.init(new KeyGenParameterSpec.Builder(KEY,
                KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256).build());
        return generator.generateKey();
    }

    @Override public synchronized String load() {
        if (!file.getBaseFile().exists()) return null;
        try {
            byte[] all = file.readFully();
            if (all.length < 29 || all.length > 8192) throw new IllegalStateException();
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, key(false), new GCMParameterSpec(128, all, 0, 12));
            cipher.updateAAD(origin);
            return new String(cipher.doFinal(all, 12, all.length - 12), StandardCharsets.UTF_8);
        } catch (Exception ignored) {
            clear();
            return null;
        }
    }

    @Override public synchronized void save(String serialized) {
        FileOutputStream out = null;
        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, key(true));
            cipher.updateAAD(origin);
            byte[] data = cipher.doFinal(serialized.getBytes(StandardCharsets.UTF_8));
            byte[] iv = cipher.getIV();
            if (iv.length != 12) throw new IllegalStateException();
            out = file.startWrite();
            out.write(ByteBuffer.allocate(iv.length + data.length).put(iv).put(data).array());
            file.finishWrite(out);
        } catch (Exception ignored) {
            if (out != null) file.failWrite(out);
            clear();
        }
    }

    @Override public synchronized void clear() {
        file.delete();
    }
}
