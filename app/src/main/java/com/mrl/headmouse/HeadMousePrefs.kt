package com.mrl.headmouse

import android.content.Context

object HeadMousePrefs {
    private const val PREFS_NAME = "head_mouse_prefs"
    private const val KEY_SENSITIVITY = "hand_sensitivity"
    private const val KEY_TRACKPAD_MODE = "trackpad_mode"
    private const val KEY_MIRROR_FRONT = "mirror_front"
    private const val KEY_USE_BACK_CAM = "use_back_cam"
    private const val KEY_SCROLL_ENABLED = "scroll_enabled"
    private const val KEY_SYSTEM_ACTIONS = "system_actions_enabled"
    private const val KEY_DWELL_BACKUP = "dwell_backup"
    private const val KEY_MINIMIZE_ON_START = "minimize_on_start"

    private fun prefs(ctx: Context) =
        ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun getSensitivity(ctx: Context): Float =
        prefs(ctx).getFloat(KEY_SENSITIVITY, 1.5f).coerceIn(0.8f, 3.0f)

    fun setSensitivity(ctx: Context, value: Float) {
        prefs(ctx).edit().putFloat(KEY_SENSITIVITY, value.coerceIn(0.8f, 3.0f)).apply()
    }

    fun isTrackpadMode(ctx: Context): Boolean =
        prefs(ctx).getBoolean(KEY_TRACKPAD_MODE, false)

    fun setTrackpadMode(ctx: Context, enabled: Boolean) {
        prefs(ctx).edit().putBoolean(KEY_TRACKPAD_MODE, enabled).apply()
    }

    fun isMirrorFront(ctx: Context): Boolean =
        prefs(ctx).getBoolean(KEY_MIRROR_FRONT, true)

    fun setMirrorFront(ctx: Context, enabled: Boolean) {
        prefs(ctx).edit().putBoolean(KEY_MIRROR_FRONT, enabled).apply()
    }

    fun isUseBackCamera(ctx: Context): Boolean =
        prefs(ctx).getBoolean(KEY_USE_BACK_CAM, false)

    fun setUseBackCamera(ctx: Context, enabled: Boolean) {
        prefs(ctx).edit().putBoolean(KEY_USE_BACK_CAM, enabled).apply()
    }

    fun isScrollEnabled(ctx: Context): Boolean =
        prefs(ctx).getBoolean(KEY_SCROLL_ENABLED, true)

    fun setScrollEnabled(ctx: Context, enabled: Boolean) {
        prefs(ctx).edit().putBoolean(KEY_SCROLL_ENABLED, enabled).apply()
    }

    fun isSystemActionsEnabled(ctx: Context): Boolean =
        prefs(ctx).getBoolean(KEY_SYSTEM_ACTIONS, true)

    fun setSystemActionsEnabled(ctx: Context, enabled: Boolean) {
        prefs(ctx).edit().putBoolean(KEY_SYSTEM_ACTIONS, enabled).apply()
    }

    fun isDwellBackup(ctx: Context): Boolean =
        prefs(ctx).getBoolean(KEY_DWELL_BACKUP, false)

    fun setDwellBackup(ctx: Context, enabled: Boolean) {
        prefs(ctx).edit().putBoolean(KEY_DWELL_BACKUP, enabled).apply()
    }

    fun isMinimizeOnStart(ctx: Context): Boolean =
        prefs(ctx).getBoolean(KEY_MINIMIZE_ON_START, true)

    fun setMinimizeOnStart(ctx: Context, enabled: Boolean) {
        prefs(ctx).edit().putBoolean(KEY_MINIMIZE_ON_START, enabled).apply()
    }
}
