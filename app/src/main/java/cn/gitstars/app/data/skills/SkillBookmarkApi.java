package cn.gitstars.app.data.skills;

import java.util.LinkedHashMap;
import java.util.Map;

import cn.gitstars.app.data.detail.SafeLinks;
import cn.gitstars.app.network.Api;
import cn.gitstars.app.network.Json;
import cn.gitstars.app.network.Problem;

public final class SkillBookmarkApi {
    private static final String PATH = "me/skills/bookmarks";
    private final Api api;

    public SkillBookmarkApi(Api api) { this.api = api; }

    private static void validate(String name) throws Problem {
        if (!SafeLinks.validName(name) || !name.matches("[a-zA-Z0-9][a-zA-Z0-9-]{0,38}/[a-zA-Z0-9_.-]{1,100}"))
            throw Problem.format();
    }

    public Map<String, Long> list() throws Problem {
        api.requireSession();
        var rows = api.get(PATH);
        if (!rows.isJsonArray()) throw Problem.format();
        Map<String, Long> result = new LinkedHashMap<>();
        for (var row : rows.getAsJsonArray()) {
            String name = Json.str(row, "fullName");
            validate(name);
            result.put(name, Json.number(row, "repoId", 0));
        }
        return result;
    }

    public void save(String name, boolean saved) throws Problem {
        validate(name);
        api.requireSession();
        String path = PATH + "/" + name;
        if (saved) {
            if (!name.equalsIgnoreCase(Json.str(api.put(path, Json.body()), "fullName"))) throw Problem.format();
        } else if (!"true".equals(Json.str(api.delete(path), "ok"))) throw Problem.format();
    }
}
