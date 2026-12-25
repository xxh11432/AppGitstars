package cn.gitstars.app.network;

import android.content.Context;

import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.nio.file.Files;
import java.util.Arrays;

import static cn.gitstars.app.AuthFixture.random;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class VaultTest {
    @Test public void encryptedWithFreshIvAndOriginBoundAndErasedOnCorruption() throws Exception {
        Context context = ApplicationProvider.getApplicationContext();
        File file = new File(context.getNoBackupFilesDir(), "test-session");
        AndroidVault vault = new AndroidVault(file, "https://test.example.org/");
        String value = random();
        try {
            vault.save(value);
            assertTrue(value.equals(vault.load()));
            byte[] first = Files.readAllBytes(file.toPath());
            vault.save(value);
            byte[] second = Files.readAllBytes(file.toPath());
            assertFalse(Arrays.equals(Arrays.copyOf(first, 12), Arrays.copyOf(second, 12)));
            assertNull(new AndroidVault(file, "https://another.example.org/").load());
            assertFalse(file.exists());
            second[second.length - 1] ^= 1;
            Files.write(file.toPath(), second);
            assertNull(vault.load());
            assertFalse(file.exists());
        } finally {
            vault.clear();
        }
    }
}
