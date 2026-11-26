package com.github.jjojala.hereish;

/** Shared text for the app's user-visible version details. */
public final class AppInfo {
    private AppInfo() {
    }

    public static String descriptionWithVersion(String description, String versionName) {
        return description + "\n\nVersion " + versionName;
    }
}
