package com.erfanbagheri.yap.data

import android.content.Context

class Prefs(context: Context) {
    private val sp = context.getSharedPreferences("yap", Context.MODE_PRIVATE)

    var token: String?
        get() = sp.getString("token", null)
        set(v) = sp.edit().putString("token", v).apply()

    var userId: String?
        get() = sp.getString("uid", null)
        set(v) = sp.edit().putString("uid", v).apply()

    var username: String?
        get() = sp.getString("username", null)
        set(v) = sp.edit().putString("username", v).apply()

    var displayName: String?
        get() = sp.getString("display_name", null)
        set(v) = sp.edit().putString("display_name", v).apply()

    var language: String
        get() = sp.getString("language", "system") ?: "system"
        set(v) = sp.edit().putString("language", v).apply()

    var theme: String
        get() = sp.getString("theme", "dark") ?: "dark"
        set(v) = sp.edit().putString("theme", v).apply()

    var dynamicColor: Boolean
        get() = sp.getBoolean("dynamic_color", false)
        set(v) = sp.edit().putBoolean("dynamic_color", v).apply()

    fun clearAuth() = sp.edit()
        .remove("token").remove("uid").remove("username").remove("display_name").apply()
}
