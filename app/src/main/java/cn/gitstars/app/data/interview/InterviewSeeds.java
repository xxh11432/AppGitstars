package cn.gitstars.app.data.interview;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import cn.gitstars.app.network.Problem;

/** Snapshot of deploy/v3-ecosystem/02_seed_interview_bank.sql. Keep IDs stable across updates. */
final class InterviewSeeds {
    static final String VERSION = "2";
    static final List<InterviewBank> BANKS = read();

    private InterviewSeeds() {}

    private static List<InterviewBank> read() {
        List<InterviewBank> banks = new ArrayList<>();
        try (var reader = new InputStreamReader(InterviewSeeds.class.getResourceAsStream(
                "/interview-seeds.json"), StandardCharsets.UTF_8)) {
            for (JsonElement bank : JsonParser.parseReader(reader).getAsJsonArray()) {
                banks.add(InterviewApi.parseBank(bank, bank.getAsJsonObject().get("questions")));
            }
        } catch (IOException | Problem invalid) {
            throw new IllegalStateException("Invalid bundled question bank", invalid);
        }
        return Collections.unmodifiableList(banks);
    }
}
