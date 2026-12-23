package com.wycstudios.runner.metadata;

public final class TelemetryVersionResolver {
    private TelemetryVersionResolver() {}

    public static String resolve(String override, String versionName) {
        if (valid(override)) return override;
        return valid(versionName) ? versionName : "0.1.0";
    }

    private static boolean valid(String value) {
        return value != null && value.length() <= 32 &&
                value.matches("[0-9]+[.][0-9]+[.][0-9]+([-.][0-9A-Za-z.]+)?");
    }
}
