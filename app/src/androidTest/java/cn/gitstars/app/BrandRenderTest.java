package cn.gitstars.app;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.WindowManager;
import android.widget.EditText;

import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Test;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;

import cn.gitstars.app.ui.login.LoginActivity;

import static org.junit.Assert.*;

public class BrandRenderTest {
    private final IsolatedRunner.TestApp app = ApplicationProvider.getApplicationContext();

    // Optional acceptance images from the isolated, empty form. Never disable FLAG_SECURE.
    private void preview(Bitmap bitmap, String name) {
        if (!"true".equals(InstrumentationRegistry.getArguments().getString("brandPreview"))) return;
        File dir = new File(app.getCacheDir(), "instrumentation-previews");
        assertTrue(dir.isDirectory() || dir.mkdirs());
        try (var output = new FileOutputStream(new File(dir, name))) {
            assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, output));
        } catch (IOException error) {
            throw new AssertionError(error);
        }
    }

    @Test public void emptyLoginBrand() {
        try (var scenario = ActivityScenario.launch(LoginActivity.class)) {
            InstrumentationRegistry.getInstrumentation().waitForIdleSync();
            scenario.onActivity(activity -> {
                assertTrue((activity.getWindow().getAttributes().flags & WindowManager.LayoutParams.FLAG_SECURE) != 0);
                assertEquals(0, ((EditText) activity.findViewById(R.id.email)).length());
                assertEquals(0, ((EditText) activity.findViewById(R.id.code)).length());
                View root = activity.findViewById(android.R.id.content);
                Bitmap image = Bitmap.createBitmap(root.getWidth(), root.getHeight(), Bitmap.Config.ARGB_8888);
                Canvas canvas = new Canvas(image);
                canvas.drawColor(activity.getColor(R.color.gs_surface));
                root.draw(canvas);
                preview(image, "login-brand-light.png");
            });
        }
    }

    @Test public void adaptiveIconSafeCircleAndWhiteOutline() {
        for (int resource : new int[]{R.drawable.ic_launcher_foreground, R.drawable.ic_launcher_monochrome}) {
            Drawable drawable = app.getDrawable(resource);
            Bitmap layer = Bitmap.createBitmap(540, 540, Bitmap.Config.ARGB_8888);
            drawable.setBounds(0, 0, 540, 540);
            drawable.draw(new Canvas(layer));
            int whites = 0;
            for (int y = 0; y < 540; y++) {
                for (int x = 0; x < 540; x++) {
                    int pixel = layer.getPixel(x, y);
                    if (Color.alpha(pixel) == 0) continue;
                    assertTrue(Math.hypot(x - 269.5, y - 269.5) <= 165);
                    if (pixel == Color.WHITE) whites++;
                }
            }
            assertTrue(whites > 5000);
        }
        Bitmap image = Bitmap.createBitmap(1024, 512, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(image);
        canvas.drawColor(0xfff6f5f0);
        Drawable icon = app.getDrawable(R.mipmap.ic_launcher);
        icon.setBounds(48, 48, 464, 464);
        icon.draw(canvas);
        Drawable brand = app.getDrawable(R.drawable.ic_brand);
        brand.setBounds(560, 48, 976, 464);
        brand.draw(canvas);
        preview(image, "launcher-icon-preview.png");
    }
}
