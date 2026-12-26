package cn.gitstars.app.ui.compare;

import com.google.gson.JsonParser;
import org.junit.Test;
import cn.gitstars.app.data.detail.RepoDetail;
import cn.gitstars.app.data.repo.RepoJson;
import cn.gitstars.app.network.Problem;
import static org.junit.Assert.*;

public class RadarEstimateTest {
    private static final String DETAIL = """
            {"id":1,"fullName":"owner/repo","license":"MIT","velocityScore":32,
             "difficulty":"intermediate","deltaSource":"snapshot","hasDockerCompose":true,
             "platforms":["Android","iOS"],"topics":["offline-first","cloud-sync"]}
            """;

    private static int[] scores(String json) throws Problem {
        return RadarEstimate.scores(new RepoDetail(RepoJson.parse(JsonParser.parseString(json))));
    }

    @Test public void axisOrderAndClosedSourceConstraintsAreExplicit() throws Problem {
        assertArrayEquals(new int[]{100, 60, 32, 100, 70}, scores(DETAIL));
        assertArrayEquals(new int[]{70, 30, 32, 30, 100}, scores(DETAIL.replace("offline-first", "offline")
                .replace("cloud-sync", "multi-device-sync").replace("intermediate", "advanced")
                .replace("MIT", "AGPL-3.0-only")));
    }

    @Test public void missingEvidenceIsNeverGuessedFromDockerOrMultiplePlatforms() throws Problem {
        for (String field : new String[]{"offline-first", "cloud-sync", "intermediate", "MIT", "velocityScore"}) {
            assertNull(scores(DETAIL.replace(field, "unknown")));
        }
        assertNull(scores(DETAIL.replace("snapshot", "pending")));
        assertNull(scores(DETAIL.replace("32", "101")));
    }
}
