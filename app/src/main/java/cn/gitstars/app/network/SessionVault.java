package cn.gitstars.app.network;

public interface SessionVault {
    String load();
    void save(String serialized);
    void clear();
}
