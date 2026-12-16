package io.github.mrafik92.quran

import android.content.Context
import android.content.SharedPreferences

/** [Preferences] in one of the app's SharedPreferences files, applied in the background as the app always did. */
class AndroidPreferences(private val preferences: SharedPreferences) : Preferences {
    override fun int(key: String, default: Int) = preferences.getInt(key, default)
    override fun float(key: String, default: Float) = preferences.getFloat(key, default)
    override fun boolean(key: String, default: Boolean) = preferences.getBoolean(key, default)
    override fun string(key: String): String? = preferences.getString(key, null)
    override fun stringSet(key: String): Set<String>? = preferences.getStringSet(key, null)

    override fun edit(change: Preferences.Editor.() -> Unit) {
        val editor = preferences.edit()
        object : Preferences.Editor {
            override fun putInt(key: String, value: Int) { editor.putInt(key, value) }
            override fun putFloat(key: String, value: Float) { editor.putFloat(key, value) }
            override fun putBoolean(key: String, value: Boolean) { editor.putBoolean(key, value) }
            override fun putString(key: String, value: String) { editor.putString(key, value) }
            override fun putStringSet(key: String, value: Set<String>) { editor.putStringSet(key, value) }
        }.change()
        editor.apply()
    }

    companion object {
        /** The `reader` and `downloads` files every build of the app has kept its state in. */
        fun named(context: Context, name: String) =
            AndroidPreferences(context.applicationContext.getSharedPreferences(name, Context.MODE_PRIVATE))
    }
}

/** The app's reader settings, in its `reader` preferences. */
fun Context.readerSettings() = ReaderSettings(AndroidPreferences.named(this, "reader"))
