package com.snovosk.zlazy;

import android.content.Context;

import org.json.JSONObject;

import java.io.File;
import java.io.IOException;
import java.util.Locale;

final class SelfUpdater {
    private static final String MANIFEST = "https://raw.githubusercontent.com/snovosk/zapret-lazy/main/android/version.json";
    private final Context context;

    SelfUpdater(Context context) {
        this.context = context.getApplicationContext();
    }

    boolean check() {
        try {
            JSONObject remote = new JSONObject(Http.text(MANIFEST, 4096));
            int versionCode = remote.getInt("versionCode");
            if (versionCode <= BuildConfig.VERSION_CODE) {
                return false;
            }
            String apkUrl = remote.getString("apk");
            String checksumUrl = remote.getString("sha256");
            File apk = new File(context.getFilesDir(), "update.apk");
            String actual = Http.download(apkUrl, apk, 60_000_000L);
            String expected = Http.text(checksumUrl, 128).trim().split("\\s+")[0].toLowerCase(Locale.US);
            if (!actual.equals(expected)) {
                apk.delete();
                throw new IOException("APK SHA-256 mismatch");
            }
            RootShell.Result install = RootShell.run("pm install -r '" + apk.getAbsolutePath() + "'", 120);
            if (!install.ok()) {
                throw new IOException("APK install failed: " + install.stderr);
            }
            return true;
        } catch (Exception ignored) {
            return false;
        }
    }
}
