package cn.gitstars.app.data.repo;

public enum Rank {
    TOTAL("total"), WEEKLY("weekly"), MONTHLY("monthly"), ACTIVE("active"), NEW("new");

    public final String type;
    Rank(String type) { this.type = type; }

    public static Rank from(String type) {
        for (Rank rank : values()) if (rank.type.equals(type)) return rank;
        return TOTAL;
    }
}
