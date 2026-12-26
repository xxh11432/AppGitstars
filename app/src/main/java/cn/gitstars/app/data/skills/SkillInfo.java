package cn.gitstars.app.data.skills;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

import cn.gitstars.app.data.repo.Repo;

public final class SkillInfo {
    private SkillInfo() {}

    public enum Host {
        CLAUDE("Claude"), CURSOR("Cursor"), CODEX("Codex"), GEMINI("Gemini");

        public final String label;
        private final Pattern keyword;

        Host(String label) {
            this.label = label;
            keyword = Pattern.compile("(?i)(?<![a-z0-9])" + label + "(?![a-z0-9])");
        }
    }

    public static String searchable(Repo repo) {
        return String.join(" ", repo.fullName(), repo.name(), repo.description(), repo.descriptionZh(),
                repo.repoSummary(), String.join(" ", repo.topics())).toLowerCase(Locale.ROOT);
    }

    /** Mention only. A keyword is not a compatibility or safety certification. */
    public static List<String> hosts(Repo repo) {
        String text = searchable(repo);
        List<String> matches = new ArrayList<>();
        for (Host host : Host.values()) if (host.keyword.matcher(text).find()) matches.add(host.label);
        return matches;
    }
}
