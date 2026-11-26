package com.github.jjojala.hereish;

/** Shared text for the app's user-visible version and license details. */
public final class AppInfo {
    private AppInfo() {
    }

    public static String descriptionWithVersion(String description, String versionName,
                                                String licenseNotice) {
        return description + "\n\nVersion " + versionName + "\n\n" + licenseNotice;
    }
}
