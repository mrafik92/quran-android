package io.github.mrafik92.quran

import platform.Foundation.NSNumber
import platform.Foundation.NSUserDefaults

/** [Preferences] in the user defaults suite [name], one per SharedPreferences file the Android app keeps. */
class UserDefaultsPreferences(name: String) : Preferences {
    private val defaults = checkNotNull(NSUserDefaults(suiteName = name))

    private fun number(key: String) = defaults.objectForKey(key)?.let { it as NSNumber }

    override fun int(key: String, default: Int) = number(key)?.intValue ?: default
    override fun float(key: String, default: Float) = number(key)?.floatValue ?: default
    override fun boolean(key: String, default: Boolean) = number(key)?.boolValue ?: default
    override fun string(key: String) = defaults.objectForKey(key)?.let { it as String }

    override fun stringSet(key: String) = defaults.objectForKey(key)?.let { value ->
        (value as List<*>).map { it as String }.toSet()
    }

    override fun edit(change: Preferences.Editor.() -> Unit) {
        object : Preferences.Editor {
            override fun putInt(key: String, value: Int) = defaults.setInteger(value.toLong(), key)
            override fun putFloat(key: String, value: Float) = defaults.setFloat(value, key)
            override fun putBoolean(key: String, value: Boolean) = defaults.setBool(value, key)
            override fun putString(key: String, value: String) = defaults.setObject(value, key)
            override fun putStringSet(key: String, value: Set<String>) = defaults.setObject(value.toList(), key)
        }.change()
    }
}
