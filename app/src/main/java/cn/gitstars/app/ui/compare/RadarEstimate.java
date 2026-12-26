package cn.gitstars.app.ui.compare;

import java.util.List;

import cn.gitstars.app.data.detail.RepoDetail;
import cn.gitstars.app.data.repo.Repo;

/** Conservative, all-or-nothing proxy. Do not infer offline or sync from Docker or platform count. */
final class RadarEstimate {
    private RadarEstimate() {}

    static int[] scores(RepoDetail detail) {
        Repo repo = detail.repo();
        List<String> topics = repo.topics();
        int offline = topics.contains("offline-first") ? 100 : topics.contains("offline") ? 70 : -1;
        int sync = topics.contains("cross-device-sync") || topics.contains("multi-device-sync") ? 100
                : topics.contains("cloud-sync") ? 70 : -1;
        int ease = switch (repo.difficulty()) {
            case "beginner" -> 100;
            case "intermediate" -> 60;
            case "advanced" -> 30;
            default -> -1;
        };
        int license = switch (detail.licenseFamily()) {
            case PERMISSIVE -> 100;
            case WEAK_COPYLEFT -> 60;
            case STRONG_COPYLEFT -> 30;
            case UNVERIFIED -> -1;
        };
        Integer activity = repo.velocityScore();
        if (offline < 0 || sync < 0 || ease < 0 || license < 0 || activity == null
                || activity < 0 || activity > 100 || "pending".equals(repo.deltaSource())) return null;
        return new int[]{offline, ease, activity, license, sync};
    }
}
