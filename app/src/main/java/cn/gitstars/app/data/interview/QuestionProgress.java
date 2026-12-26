package cn.gitstars.app.data.interview;

public record QuestionProgress(boolean saved, boolean marked, Mastery mastery, int checks) {
    public static final QuestionProgress EMPTY = new QuestionProgress(false, false, Mastery.UNRATED, 0);

    public boolean checked(int index) { return (checks & (1 << index)) != 0; }
    public QuestionProgress toggleCheck(int index) {
        return new QuestionProgress(saved, marked, mastery, checks ^ (1 << index));
    }
    public QuestionProgress toggleSaved() { return new QuestionProgress(!saved, marked, mastery, checks); }
    public QuestionProgress toggleMarked() { return new QuestionProgress(saved, !marked, mastery, checks); }
    public QuestionProgress rate(Mastery value) { return new QuestionProgress(saved, marked, value, checks); }
}
