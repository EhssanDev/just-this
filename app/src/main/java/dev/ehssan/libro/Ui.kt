package dev.ehssan.libro

import android.content.Context
import android.content.res.Configuration
import android.view.WindowInsets
import java.util.Locale

fun Context.dpf(v: Float) = v * resources.displayMetrics.density
fun Context.dp(v: Int) = (v * resources.displayMetrics.density).toInt()

object Ui {
    /** left, top, right, bottom insets (system bars + display cutout). */
    @Suppress("DEPRECATION")
    fun insets(i: WindowInsets): IntArray =
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            val x = i.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            intArrayOf(x.left, x.top, x.right, x.bottom)
        } else intArrayOf(i.systemWindowInsetLeft, i.systemWindowInsetTop, i.systemWindowInsetRight, i.systemWindowInsetBottom)
}

object Lang {
    /** Applies the language chosen inside the app (empty = follow the phone). */
    fun wrap(c: Context): Context {
        val code = c.getSharedPreferences("lib", Context.MODE_PRIVATE).getString("lang", "") ?: ""
        if (code.isEmpty()) return c
        val loc = Locale(code)
        Locale.setDefault(loc)
        val cfg = Configuration(c.resources.configuration)
        cfg.setLocale(loc)
        cfg.setLayoutDirection(loc)
        return c.createConfigurationContext(cfg)
    }

    fun get(c: Context) = c.getSharedPreferences("lib", Context.MODE_PRIVATE).getString("lang", "") ?: ""
    fun set(c: Context, code: String) = c.getSharedPreferences("lib", Context.MODE_PRIVATE).edit().putString("lang", code).apply()
}
