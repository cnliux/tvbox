package com.github.catvod.utils;

import android.content.Context;
import android.content.SharedPreferences;

import com.github.catvod.Init;

public class Prefers {

    /** 本项目无 androidx.preference：直接用应用私有 SharedPreferences，键空间与原实现隔离。 */
    public static SharedPreferences getPrefers() {
        Context context = Init.context();
        if (context == null) throw new IllegalStateException("catvod init context missing");
        return context.getApplicationContext().getSharedPreferences("tvbox_catvod", Context.MODE_PRIVATE);
    }

    public static String getString(String key) {
        return getString(key, "");
    }

    public static String getString(String key, String defaultValue) {
        try {
            return getPrefers().getString(key, defaultValue);
        } catch (Exception e) {
            return defaultValue;
        }
    }

    public static int getInt(String key) {
        return getInt(key, 0);
    }

    public static int getInt(String key, int defaultValue) {
        try {
            return getPrefers().getInt(key, defaultValue);
        } catch (Exception e) {
            return defaultValue;
        }
    }

    public static long getLong(String key) {
        return getLong(key, 0L);
    }

    public static long getLong(String key, long defaultValue) {
        try {
            return getPrefers().getLong(key, defaultValue);
        } catch (Exception e) {
            return defaultValue;
        }
    }

    public static float getFloat(String key) {
        return getFloat(key, 0f);
    }

    public static float getFloat(String key, float defaultValue) {
        try {
            return getPrefers().getFloat(key, defaultValue);
        } catch (Exception e) {
            return defaultValue;
        }
    }

    public static boolean getBoolean(String key) {
        return getBoolean(key, false);
    }

    public static boolean getBoolean(String key, boolean defaultValue) {
        try {
            return getPrefers().getBoolean(key, defaultValue);
        } catch (Exception e) {
            return defaultValue;
        }
    }

    public static void put(String key, Object obj) {
        if (obj == null) return;
        if (obj instanceof String val) {
            getPrefers().edit().putString(key, val).apply();
        } else if (obj instanceof Boolean val) {
            getPrefers().edit().putBoolean(key, val).apply();
        } else if (obj instanceof Float val) {
            getPrefers().edit().putFloat(key, val).apply();
        } else if (obj instanceof Integer val) {
            getPrefers().edit().putInt(key, val).apply();
        } else if (obj instanceof Long val) {
            getPrefers().edit().putLong(key, val).apply();
        } else if (obj instanceof Number val) {
            if (val.toString().contains(".")) put(key, val.floatValue());
            else put(key, val.intValue());
        }
    }

    public static void remove(String key) {
        getPrefers().edit().remove(key).apply();
    }
}
