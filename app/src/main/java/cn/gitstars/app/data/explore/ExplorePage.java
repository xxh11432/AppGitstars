package cn.gitstars.app.data.explore;

import com.google.gson.JsonElement;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import cn.gitstars.app.data.repo.Repo;
import cn.gitstars.app.data.repo.RepoJson;
import cn.gitstars.app.network.Json;
import cn.gitstars.app.network.Problem;

public record ExplorePage(List<Repo> items, long total, int page, int size) {
    static final int SIZE = 20;

    public ExplorePage {
        items = Collections.unmodifiableList(new ArrayList<>(items));
    }

    static ExplorePage parse(JsonElement root, int requested) throws Problem {
        long total = Json.number(root, "total", -1);
        JsonElement rows = Json.object(root).get("items");
        if (total < 0 || Json.number(root, "page", -1) != requested
                || Json.number(root, "size", -1) != SIZE || rows == null || !rows.isJsonArray()
                || rows.getAsJsonArray().size() > SIZE) throw Problem.format();
        List<Repo> items = new ArrayList<>();
        for (JsonElement row : rows.getAsJsonArray()) items.add(RepoJson.parse(row));
        return new ExplorePage(items, total, requested, SIZE);
    }

    boolean hasMore() {
        return !items.isEmpty() && page < Integer.MAX_VALUE && (long) page * size < total;
    }
}
