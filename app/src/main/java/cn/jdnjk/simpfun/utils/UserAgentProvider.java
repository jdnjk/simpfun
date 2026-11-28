package cn.jdnjk.simpfun.utils;

import android.os.Build;

import cn.jdnjk.simpfun.BuildConfig;

import okhttp3.OkHttpClient;

public final class UserAgentProvider {

    private static final String CHROME_VERSION = "149.0.0.0";

    private static volatile String cached;

    private UserAgentProvider() {
    }

    public static String get() {
        String ua = cached;
        if (ua != null) {
            return ua;
        }
        synchronized (UserAgentProvider.class) {
            if (cached == null) {
                cached = build();
            }
            return cached;
        }
    }

    public static void applyTo(OkHttpClient.Builder builder) {
        builder.addInterceptor(chain -> chain.proceed(
                chain.request().newBuilder().header("User-Agent", get()).build()));
    }

    private static String build() {
        String buildId = sanitize(Build.ID, sanitize(Build.DISPLAY, "unknown"));
        return "Mozilla/5.0 (Linux; Android " + sanitize(Build.VERSION.RELEASE, "10")
                + "; " + sanitize(Build.MODEL, "Android")
                + " Build/" + buildId + ")"
                + " AppleWebKit/537.36 (KHTML, like Gecko)"
                + " Chrome/" + CHROME_VERSION
                + " Mobile Safari/537.36 SimpfunAPP/" + BuildConfig.VERSION_NAME;
    }

    private static String sanitize(String value, String fallback) {
        if (value == null) {
            return fallback;
        }
        String trimmed = value.trim();
        if (trimmed.isEmpty()) {
            return fallback;
        }
        StringBuilder sb = new StringBuilder(trimmed.length());
        for (int i = 0; i < trimmed.length(); i++) {
            char c = trimmed.charAt(i);
            if (c == ' ') {
                sb.append('_');
            } else if (c > 0x20 && c < 0x7F) {
                sb.append(c);
            }
        }
        return sb.length() == 0 ? fallback : sb.toString();
    }
}
