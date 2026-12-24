package cn.gitstars.app.network;

import java.net.URI;

import cn.gitstars.app.BuildConfig;

/** A single immutable gateway origin per installed build. */
public final class Gateway {
    private Gateway() {}

    public static URI configured() {
        return parse(BuildConfig.GATEWAY, BuildConfig.DEBUG);
    }

    static URI parse(String value, boolean debug) {
        if (value == null || value.isEmpty()) return null;
        URI base = URI.create(value);
        String host = base.getHost();
        boolean local = debug && host != null && "http".equals(base.getScheme())
                && ("localhost".equals(host) || "127.0.0.1".equals(host) || "10.0.2.2".equals(host));
        if (host == null || (!local && !"https".equals(base.getScheme()))
                || base.getRawUserInfo() != null || base.getRawQuery() != null
                || base.getRawFragment() != null || !"/".equals(base.getRawPath())
                || base.getPort() == 0 || base.getPort() > 65535) {
            throw new IllegalArgumentException("Invalid gateway origin");
        }
        return base;
    }
}
