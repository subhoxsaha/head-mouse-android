package com.mrl.headmouse

import android.content.Context
import java.io.File

object HeadMousePrefs {
    private const val PREFS_NAME = "head_mouse_prefs"
    private const val KEY_SENSITIVITY = "sensitivity"
    private const val KEY_CLICK_MODE = "click_mode"
    private const val KEY_AUTO_RECENTER = "auto_recenter"
    private const val KEY_TINY_ONNX = "tiny_onnx"
    private const val KEY_MINIMIZE_ON_START = "minimize_on_start"
    private const val KEY_ACTIVE_MODEL_NAME = "active_model_name"
    private const val KEY_ACTIVE_MODEL_FILE = "active_model_file"

    const val MODE_BLINK = "blink"
    const val MODE_DWELL = "dwell"
    const val MODE_BOTH = "both"

    private fun prefs(ctx: Context) =
        ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun getSensitivity(ctx: Context): Float =
        prefs(ctx).getFloat(KEY_SENSITIVITY, 2.5f).coerceIn(1.2f, 4.5f)

    fun setSensitivity(ctx: Context, value: Float) {
        prefs(ctx).edit().putFloat(KEY_SENSITIVITY, value.coerceIn(1.2f, 4.5f)).apply()
    }

    fun getClickMode(ctx: Context): String =
        prefs(ctx).getString(KEY_CLICK_MODE, MODE_BLINK) ?: MODE_BLINK

    fun setClickMode(ctx: Context, mode: String) {
        prefs(ctx).edit().putString(KEY_CLICK_MODE, mode).apply()
    }

    fun isAutoRecenter(ctx: Context): Boolean =
        prefs(ctx).getBoolean(KEY_AUTO_RECENTER, true)

    fun setAutoRecenter(ctx: Context, enabled: Boolean) {
        prefs(ctx).edit().putBoolean(KEY_AUTO_RECENTER, enabled).apply()
    }

    fun useTinyOnnxBlink(ctx: Context): Boolean =
        prefs(ctx).getBoolean(KEY_TINY_ONNX, true)

    fun setUseTinyOnnxBlink(ctx: Context, enabled: Boolean) {
        prefs(ctx).edit().putBoolean(KEY_TINY_ONNX, enabled).apply()
    }

    fun isMinimizeOnStart(ctx: Context): Boolean =
        prefs(ctx).getBoolean(KEY_MINIMIZE_ON_START, true)

    fun setMinimizeOnStart(ctx: Context, enabled: Boolean) {
        prefs(ctx).edit().putBoolean(KEY_MINIMIZE_ON_START, enabled).apply()
    }

    fun getOtaModelFile(ctx: Context): File {
        val dir = File(ctx.filesDir, "models")
        if (!dir.exists()) dir.mkdirs()
        return File(dir, "active_eye_model.onnx")
    }

    fun getActiveModelLabel(ctx: Context): String =
        prefs(ctx).getString(KEY_ACTIVE_MODEL_NAME, "Bundled (eye_model.onnx)")
            ?: "Bundled (eye_model.onnx)"

    fun setActiveModel(ctx: Context, name: String, fileName: String) {
        prefs(ctx).edit()
            .putString(KEY_ACTIVE_MODEL_NAME, name)
            .putString(KEY_ACTIVE_MODEL_FILE, fileName)
            .apply()
    }
}
