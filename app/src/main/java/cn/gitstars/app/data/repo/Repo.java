package cn.gitstars.app.data.repo;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Public fields only. Server local timestamps deliberately retain their original offset-free text. */
public record Repo(long id, String fullName, String name, String owner, String description,
                   String descriptionZh, String homepage, String language, String license, Integer stars, Integer forks,
                   Integer watchers, Integer openIssues, Integer heatScore, List<String> topics,
                   String category, String platform, List<String> platforms, String latestReleaseTag,
                   String latestReleaseAt, String defaultBranch, String pushedAt, String createdAt,
                   String repoSummary, String poolType, String track, List<String> tracks,
                   String skillKind, String difficulty, String deployMode, Integer learnScore,
                   Boolean isHotFeatured, Long sizeKb, Boolean isFork, Boolean isTemplate,
                   Boolean hasDockerCompose, LocalSignals localSignals, String deltaSource,
                   Integer velocityScore, Boolean inCatalog, Integer catalogVersion) {
    /** Null means unreported, distinct from a checked and absent file. */
    public record LocalSignals(Boolean hasDockerCompose, Boolean hasDockerfile, Boolean hasEnvExample,
                               Boolean hasManifest, Boolean hasTests, Boolean hasReadmeSetup) {}

    /** Legacy callers and snapshots have no Catalog V2 metadata. */
    public Repo(long id, String fullName, String name, String owner, String description,
                String descriptionZh, String homepage, String language, String license, Integer stars,
                Integer forks, Integer watchers, Integer openIssues, Integer heatScore, List<String> topics,
                String category, String platform, List<String> platforms, String latestReleaseTag,
                String latestReleaseAt, String defaultBranch, String pushedAt, String createdAt,
                String repoSummary) {
        this(id, fullName, name, owner, description, descriptionZh, homepage, language, license, stars,
                forks, watchers, openIssues, heatScore, topics, category, platform, platforms,
                latestReleaseTag, latestReleaseAt, defaultBranch, pushedAt, createdAt, repoSummary,
                "", "", Collections.emptyList(), "", "", "", null, null, null, null, null, null,
                null, "", null, null, null);
    }

    public Repo {
        descriptionZh = descriptionZh == null ? "" : descriptionZh.trim();
        topics = Collections.unmodifiableList(new ArrayList<>(topics));
        platforms = Collections.unmodifiableList(new ArrayList<>(platforms));
        tracks = tracks == null ? Collections.emptyList() : Collections.unmodifiableList(new ArrayList<>(tracks));
    }

    public String displayDescription() {
        return descriptionZh.isEmpty() ? description : descriptionZh;
    }

    /** Cards and sharing prefer the translation, then GitHub's original, then the GitStars dossier. */
    public String summary() {
        String intro = displayDescription();
        return intro.isEmpty() ? repoSummary : intro;
    }

    public List<String> displayPlatforms() {
        return platforms.isEmpty() && !platform.isEmpty() ? Collections.singletonList(platform) : platforms;
    }
}
