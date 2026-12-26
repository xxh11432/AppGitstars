package cn.gitstars.app.data.interview;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public record InterviewQuestion(String id, String bankId, String title, Difficulty difficulty,
                                boolean isFeatured, boolean scenario, String answer, List<String> points,
                                String code, String followUp, List<String> checks, String fullName,
                                int seq, List<String> tags) {
    public enum Difficulty { EASY, MEDIUM, HARD }
    public InterviewQuestion {
        tags = Collections.unmodifiableList(new ArrayList<>(tags));
        points = Collections.unmodifiableList(new ArrayList<>(points));
        checks = Collections.unmodifiableList(new ArrayList<>(checks));
    }
}
