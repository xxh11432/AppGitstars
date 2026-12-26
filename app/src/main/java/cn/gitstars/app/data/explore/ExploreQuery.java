package cn.gitstars.app.data.explore;

import java.util.Collections;
import java.util.EnumMap;
import java.util.Map;

/** Immutable snapshot. A sheet edits a separate copy until Apply. */
public record ExploreQuery(String keyword, Map<Filter, String> filters, Sort sort, boolean ascending) {
    public enum Filter {
        CATEGORY("category"), LANGUAGE("language"), TOPIC("topic"), PLATFORM("platform"), LICENSE("license"),
        POOL("pool"), TRACK("track"), DIFFICULTY("difficulty"), DEPLOY_MODE("deployMode"),
        HAS_DOCKER_COMPOSE("hasDockerCompose"), SKILL_KIND("skillKind");

        final String key;
        Filter(String key) { this.key = key; }
    }

    public enum Sort {
        STARS("stars"), FORKS("forks"), PUSHED("pushedAt"), CREATED("created"), ACTIVE("active");

        final String key;
        Sort(String key) { this.key = key; }
    }

    public static final ExploreQuery DEFAULT = new ExploreQuery("", Collections.emptyMap(), Sort.STARS, false);

    public ExploreQuery {
        keyword = trim(keyword);
        EnumMap<Filter, String> copy = new EnumMap<>(Filter.class);
        filters.forEach((key, value) -> {
            String clean = trim(value);
            if (!clean.isEmpty()) copy.put(key, clean);
        });
        filters = Collections.unmodifiableMap(copy);
    }

    // String.strip() isn't available on API 26. Include full-width spaces from Chinese keyboards.
    private static String trim(String value) {
        if (value == null) return "";
        int start = 0, end = value.length();
        while (start < end && Character.isWhitespace(value.charAt(start))) start++;
        while (end > start && Character.isWhitespace(value.charAt(end - 1))) end--;
        return value.substring(start, end);
    }

    public ExploreQuery search(String text) {
        return new ExploreQuery(text, filters, sort, ascending);
    }

    public ExploreQuery change(Filter key, String value) {
        EnumMap<Filter, String> copy = new EnumMap<>(Filter.class);
        copy.putAll(filters);
        copy.put(key, value);
        return withFilters(copy);
    }

    public ExploreQuery withFilters(Map<Filter, String> values) {
        return new ExploreQuery(keyword, values, sort, ascending);
    }

    public ExploreQuery sorted(Sort field, boolean asc) {
        return new ExploreQuery(keyword, filters, field, asc);
    }

    @Override public String toString() { return "ExploreQuery[" + sort + "]"; }
}
