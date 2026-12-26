package cn.gitstars.app.data.interview;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public record InterviewBank(String id, String name, List<String> categories, List<InterviewQuestion> questions,
                            String category, String tabGroup, String iconKey, String colorKey,
                            String description, int sortOrder) {
    public InterviewBank {
        categories = Collections.unmodifiableList(new ArrayList<>(categories));
        questions = Collections.unmodifiableList(new ArrayList<>(questions));
    }
}
