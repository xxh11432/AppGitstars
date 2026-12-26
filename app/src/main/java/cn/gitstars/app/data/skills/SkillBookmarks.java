package cn.gitstars.app.data.skills;

import android.content.Context;

import com.google.gson.JsonParser;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

import cn.gitstars.app.data.DeviceStore;
import cn.gitstars.app.data.detail.SafeLinks;
import cn.gitstars.app.data.repo.Repo;
import cn.gitstars.app.data.repo.RepoJson;
import cn.gitstars.app.network.Problem;

/** A public snapshot keeps a saved item accessible offline and beyond the first page. */
public final class SkillBookmarks {
    public static final String FILE = "skill_bookmarks_v1";
    private final DeviceStore store;

    public SkillBookmarks(Context context) { this(DeviceStore.open(context, FILE)); }
    public SkillBookmarks(DeviceStore store) { this.store = store; }

    public boolean contains(String name) {
        return SafeLinks.validName(name) && !store.get(name.toLowerCase(Locale.ROOT)).isEmpty();
    }

    public void toggle(Repo repo) {
        if (!SafeLinks.validName(repo.fullName())) return;
        String key = repo.fullName().toLowerCase(Locale.ROOT);
        store.put(key, contains(key) ? null : RepoJson.snapshot(repo));
    }

    public int count() { return store.keys().size(); }

    public List<Repo> all() {
        List<Repo> result = new ArrayList<>();
        for (String key : store.keys()) {
            try {
                Repo repo = RepoJson.parse(JsonParser.parseString(store.get(key)));
                if (SafeLinks.validName(key) && key.equalsIgnoreCase(repo.fullName())) result.add(repo);
            } catch (Problem | RuntimeException malformed) {
                // Ignore an unreadable local snapshot without dropping other bookmarks.
            }
        }
        result.sort(Comparator.comparing(Repo::stars, Comparator.nullsLast(Comparator.reverseOrder()))
                .thenComparing(Repo::fullName));
        return result;
    }
}
