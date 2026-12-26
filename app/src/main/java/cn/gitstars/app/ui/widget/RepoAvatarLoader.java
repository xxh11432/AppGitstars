package cn.gitstars.app.ui.widget;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.LruCache;
import android.widget.TextView;

import androidx.core.graphics.drawable.RoundedBitmapDrawableFactory;

import java.io.File;
import java.io.IOException;
import java.lang.ref.WeakReference;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

import cn.gitstars.app.GitStarsApp;
import cn.gitstars.app.R;
import cn.gitstars.app.data.detail.SafeLinks;
import okhttp3.CookieJar;
import okhttp3.HttpUrl;
import okhttp3.OkHttpClient;
import okhttp3.Request;

/** Public GitHub owners only. Never use the gateway session or a URL supplied by a card. */
public final class RepoAvatarLoader {
    private static final int MAX_BYTES = 256 * 1024;
    private static final int TARGET = 96;
    private static final String CDN = "avatars.githubusercontent.com";

    private RepoAvatarLoader() {}

    static HttpUrl url(String name) {
        if (!SafeLinks.validName(name)) return null;
        String owner = name.substring(0, name.indexOf('/')).toLowerCase(Locale.ROOT);
        if (!owner.matches("[a-z0-9][a-z0-9_-]{0,38}") || !name.substring(name.indexOf('/') + 1)
                .matches("[a-zA-Z0-9._-]{1,100}")) return null;
        return new HttpUrl.Builder().scheme("https").host("github.com").addPathSegment(owner + ".png")
                .addQueryParameter("size", Integer.toString(TARGET)).build();
    }

    static HttpUrl redirect(int status, String location) {
        if (status != 301 && status != 302 && status != 303 && status != 307 && status != 308) return null;
        if (!SafeLinks.isHttps(location)) return null;
        URI uri = URI.create(location);
        if (!CDN.equalsIgnoreCase(uri.getHost()) || uri.getFragment() != null
                || uri.getPort() != -1 && uri.getPort() != 443
                || !uri.getRawPath().matches("/[a-zA-Z0-9_/-]+")) return null;
        HttpUrl target = HttpUrl.get(location);
        return CDN.equals(target.host()) ? target : null;
    }

    public static void bind(TextView view, String name, boolean circle) {
        var context = view.getContext();
        var fallback = new GradientDrawable();
        fallback.setColor(UiStyle.avatarBackground(context, name));
        if (circle) fallback.setShape(GradientDrawable.OVAL);
        else fallback.setCornerRadius(view.getResources().getDimension(R.dimen.gs_radius_sm));
        view.setBackground(fallback);
        view.setTextColor(UiStyle.avatarForeground(context, name));
        view.setText(UiStyle.monogram(name));
        view.setTag(R.id.repo_avatar_owner, null);
        if (context.getApplicationContext().getClass() != GitStarsApp.class) return;
        HttpUrl url = url(name);
        if (url == null) return;
        String owner = url.pathSegments().get(0);
        view.setTag(R.id.repo_avatar_owner, owner);
        Cache.load(new Target(new WeakReference<>(view), circle), owner, url);
    }

    private record Target(WeakReference<TextView> ref, boolean circle) {
        void show(String owner, Bitmap bitmap) {
            TextView view = ref.get();
            if (view == null || !owner.equals(view.getTag(R.id.repo_avatar_owner))) return;
            var image = RoundedBitmapDrawableFactory.create(view.getResources(), bitmap);
            if (circle) image.setCircular(true);
            else image.setCornerRadius(view.getResources().getDimension(R.dimen.gs_radius_sm));
            view.setText("");
            view.setBackground(image);
        }
    }

    // Lazy initialization keeps URL policy usable without an Android runtime.
    private static final class Cache {
        private static final Handler MAIN = new Handler(Looper.getMainLooper());
        private static final ThreadPoolExecutor IO = new ThreadPoolExecutor(4, 4, 20, TimeUnit.SECONDS,
                new ArrayBlockingQueue<>(64));
        private static final OkHttpClient HTTP = new OkHttpClient.Builder()
                .cookieJar(CookieJar.NO_COOKIES).followRedirects(false).followSslRedirects(false)
                .retryOnConnectionFailure(false).connectTimeout(4, TimeUnit.SECONDS)
                .readTimeout(5, TimeUnit.SECONDS).callTimeout(7, TimeUnit.SECONDS).build();
        private static final LruCache<String, Bitmap> MEMORY = new LruCache<>(5 * 1024 * 1024) {
            @Override protected int sizeOf(String key, Bitmap value) { return value.getAllocationByteCount(); }
        };
        private static final LruCache<String, Long> FAILURES = new LruCache<>(400);
        // Accessed only on the main thread. Coalesce concurrent views for the same owner.
        private static final Map<String, List<Target>> PENDING = new HashMap<>();

        static void load(Target target, String owner, HttpUrl url) {
            Bitmap cached = MEMORY.get(owner);
            if (cached != null) {
                target.show(owner, cached);
                return;
            }
            Long retry = FAILURES.get(owner);
            if (retry != null && retry > SystemClock.elapsedRealtime()) return;
            List<Target> waiters = PENDING.computeIfAbsent(owner, ignored -> new ArrayList<>());
            waiters.add(target);
            if (waiters.size() > 1) return;
            var app = target.ref().get().getContext().getApplicationContext();
            try {
                IO.execute(() -> {
                    Bitmap result = null;
                    try {
                        File folder = new File(app.getCacheDir(), "repo-avatars");
                        File file = new File(folder, owner);
                        if (file.length() > 0 && file.length() <= MAX_BYTES) {
                            try { result = decode(Files.readAllBytes(file.toPath())); }
                            catch (IOException ignored) { /* Evicted. */ }
                        }
                        if (result != null) {
                            file.setLastModified(System.currentTimeMillis());
                        } else {
                            byte[] bytes = fetch(url, false);
                            if (bytes != null && (result = decode(bytes)) != null) save(file, bytes);
                        }
                    } catch (IOException | RuntimeException ignored) {
                        // A disk write failure still leaves the decoded bitmap usable.
                    }
                    Bitmap image = result;
                    MAIN.post(() -> finish(owner, image));
                });
            } catch (RejectedExecutionException busy) {
                PENDING.remove(owner);
            }
        }

        private static void finish(String owner, Bitmap bitmap) {
            List<Target> targets = PENDING.remove(owner);
            if (bitmap == null) {
                FAILURES.put(owner, SystemClock.elapsedRealtime() + 60_000);
                return;
            }
            MEMORY.put(owner, bitmap);
            for (Target target : targets) target.show(owner, bitmap);
        }

        private static byte[] fetch(HttpUrl url, boolean redirected) throws IOException {
            var request = new Request.Builder().url(url).header("Accept", "image/*").build();
            HttpUrl next;
            try (var response = HTTP.newCall(request).execute()) {
                if (response.code() == 200) {
                    var body = response.body();
                    if (body == null || body.contentType() == null || !"image".equals(body.contentType().type())
                            || body.contentLength() > MAX_BYTES || body.source().request(MAX_BYTES + 1L)) return null;
                    return body.bytes();
                }
                next = redirected ? null : redirect(response.code(), response.header("Location"));
            }
            return next == null ? null : fetch(next, true);
        }

        private static Bitmap decode(byte[] bytes) {
            var opts = new BitmapFactory.Options();
            opts.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(bytes, 0, bytes.length, opts);
            int max = Math.max(opts.outWidth, opts.outHeight);
            if (max > 4096 || Math.min(opts.outWidth, opts.outHeight) < 1) return null;
            opts.inJustDecodeBounds = false;
            opts.inSampleSize = 1;
            while (max / opts.inSampleSize >= TARGET * 2) opts.inSampleSize *= 2;
            Bitmap bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.length, opts);
            if (bitmap == null) return null;
            int side = Math.min(bitmap.getWidth(), bitmap.getHeight());
            return Bitmap.createBitmap(bitmap, (bitmap.getWidth() - side) / 2,
                    (bitmap.getHeight() - side) / 2, side, side);
        }

        private static synchronized void save(File file, byte[] bytes) throws IOException {
            File folder = file.getParentFile();
            if (folder == null || !folder.isDirectory() && !folder.mkdirs()) return;
            var temp = new File(folder, ".tmp").toPath();
            Files.write(temp, bytes);
            Files.move(temp, file.toPath(), StandardCopyOption.REPLACE_EXISTING);
            File[] files = folder.listFiles();
            if (files == null) return;
            Arrays.sort(files, Comparator.comparingLong(File::lastModified).reversed());
            long total = 0;
            for (int i = 0; i < files.length; i++) {
                total += files[i].length();
                if (i >= 400 || total > 12L * 1024 * 1024) Files.deleteIfExists(files[i].toPath());
            }
        }
    }
}
