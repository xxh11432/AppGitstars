package cn.gitstars.app.data;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.Set;

/** Per-device choices, deliberately separate from login, network clients and account data. */
public interface DeviceStore {
    String get(String key);
    void put(String key, String value);
    Set<String> keys();

    static DeviceStore open(Context context, String name) {
        SharedPreferences preferences = context.getApplicationContext().getSharedPreferences(name, Context.MODE_PRIVATE);
        return new DeviceStore() {
            public String get(String key) { return preferences.getString(key, ""); }
            public void put(String key, String value) {
                preferences.edit().putString(key, value).apply(); // null removes the entry.
            }
            public Set<String> keys() { return preferences.getAll().keySet(); }
        };
    }
}
