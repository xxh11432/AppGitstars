package cn.gitstars.app.data.interview;

import java.util.List;

public interface InterviewRepository {
    enum Tab { GRID, FUNDAMENTALS, SCENARIOS }
    enum Filter { ALL, TODO, MASTERED, SAVED, MARKED, FEATURED }
    enum Order { DEFAULT, EASY_FIRST, HARD_FIRST }

    List<InterviewBank> banks(String category, String search);
    InterviewBank bank(String id);
    List<InterviewQuestion> search(Tab tab, String category, String search);
    List<InterviewQuestion> questions(InterviewBank bank, Filter filter, Order order);
    QuestionProgress progress(InterviewQuestion question);
    void save(InterviewQuestion question, QuestionProgress progress);
    int mastered(InterviewBank bank);
    int mastered();
    int total();
    void visit(InterviewQuestion question);
    InterviewQuestion last();
    InterviewQuestion resume(InterviewBank bank);
    boolean reminderVisible();
    void dismissReminder();
}
