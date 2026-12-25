package cn.gitstars.app.data.repo;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Public fields only. Server local timestamps deliberately retain their original offset-free text. */
public record Repo(long id, String fullName, String name, String owner, String description,
                   String homepage, String language, String license, Integer stars, Integer forks,
                   Integer watchers, Integer openIssues, Integer heatScore, List<String> topics,
                   String category, String platform, List<String> platforms, String latestReleaseTag,
                   String latestReleaseAt, String defaultBranch, String pushedAt, String createdAt,
                   String repoSummary) {
    public Repo {
        topics = Collections.unmodifiableList(new ArrayList<>(topics));
        platforms = Collections.unmodifiableList(new ArrayList<>(platforms));
    }

    public String summary() {
        return repoSummary.isEmpty() ? description : repoSummary;
    }

    public List<String> displayPlatforms() {
        return platforms.isEmpty() && !platform.isEmpty() ? Collections.singletonList(platform) : platforms;
    }
}
