package cn.gitstars.app.data.explore;

import com.google.gson.JsonElement;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

import cn.gitstars.app.data.explore.ExploreQuery.Filter;
import cn.gitstars.app.network.Json;
import cn.gitstars.app.network.Problem;

public final class Meta {
    public record Facet(String name, String slug, long count) {
        public String value(Filter key) {
            return switch (key) {
                case PLATFORM, TOPIC, POOL, TRACK, DIFFICULTY, DEPLOY_MODE, SKILL_KIND -> slug;
                case LANGUAGE, CATEGORY, LICENSE, HAS_DOCKER_COMPOSE -> name;
            };
        }
    }

    private final Map<Filter, List<Facet>> groups = new EnumMap<>(Filter.class);

    private Meta() {}

    public List<Facet> options(Filter key) {
        return groups.getOrDefault(key, Collections.emptyList());
    }

    public String label(Filter key, String value) {
        for (Facet facet : options(key)) if (facet.value(key).equals(value)) return facet.name;
        return value;
    }

    static Meta parse(JsonElement root) throws Problem {
        Meta meta = new Meta();
        meta.read(root, Filter.CATEGORY, "categories");
        meta.read(root, Filter.LANGUAGE, "languages");
        meta.read(root, Filter.TOPIC, "topics");
        meta.read(root, Filter.PLATFORM, "platforms");
        meta.optional(root, Filter.POOL, "pools");
        meta.optional(root, Filter.TRACK, "tracks");
        meta.optional(root, Filter.DIFFICULTY, "difficulties");
        meta.optional(root, Filter.DEPLOY_MODE, "deployModes");
        return meta;
    }

    private void optional(JsonElement root, Filter key, String field) {
        if (!Json.object(root).has(field)) return;
        try { read(root, key, field); }
        catch (Problem malformed) { /* Older or partial catalogs still have usable core facets. */ }
    }

    private void read(JsonElement root, Filter key, String field) throws Problem {
        JsonElement list = Json.object(root).get(field);
        if (list == null || !list.isJsonArray()) throw Problem.format();
        List<Facet> options = new ArrayList<>();
        for (JsonElement item : list.getAsJsonArray()) {
            Facet facet = new Facet(Json.str(item, "name"), Json.str(item, "slug"),
                    Json.number(item, "count", -1));
            if (facet.name.isEmpty() || facet.value(key).isEmpty() || facet.count < 0) {
                throw Problem.format();
            }
            options.add(facet);
        }
        groups.put(key, Collections.unmodifiableList(options));
    }
}
