package cn.gitstars.app.data;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;

public final class MemoryDeviceStore implements DeviceStore {
    private final Map<String, String> values = new HashMap<>();
    @Override public String get(String key) { return values.getOrDefault(key, ""); }
    @Override public void put(String key, String value) {
        if (value == null) values.remove(key);
        else values.put(key, value);
    }
    @Override public Set<String> keys() { return values.keySet(); }
}
