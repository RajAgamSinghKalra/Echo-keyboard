package com.echokey;

import android.content.Context;
import android.content.SharedPreferences;
import android.app.ActivityManager;
import android.os.Build;

/** Persisted settings for the on-device keyboard. */
final class Prefs {
    private static final String FILE = "echokey";

    private Prefs() {}

    private static SharedPreferences sp(Context c) {
        return c.getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    static void load(Context c) {
        sp(c);
    }

    static void setPersona(Context c, String persona) {
        sp(c).edit().putString("persona", persona).apply();
    }

    static String persona(Context c) {
        return sp(c).getString("persona", "");
    }

    static void setMaxScrolls(Context c, int n) {
        sp(c).edit().putInt("scrolls", n).apply();
    }

    static int maxScrolls(Context c) {
        return sp(c).getInt("scrolls", 1);
    }

    static void setTextModelId(Context c, String id) {
        sp(c).edit().putString("text_model", id).apply();
    }

    static String textModelId(Context c) {
        String saved = sp(c).getString("text_model", "");
        if (saved != null && !saved.isEmpty()) return saved;
        ActivityManager am = (ActivityManager) c.getSystemService(Context.ACTIVITY_SERVICE);
        ActivityManager.MemoryInfo memory = new ActivityManager.MemoryInfo();
        am.getMemoryInfo(memory);
        boolean is64Bit = Build.SUPPORTED_64_BIT_ABIS.length > 0;
        return DeviceModelPolicy.defaultTextModel(
                memory.totalMem, am.isLowRamDevice(), is64Bit);
    }
}
