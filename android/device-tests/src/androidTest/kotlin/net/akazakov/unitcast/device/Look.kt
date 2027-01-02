package net.akazakov.unitcast.device

import android.app.UiAutomation
import android.content.res.Configuration
import android.os.Build
import android.os.LocaleList
import androidx.test.platform.app.InstrumentationRegistry
import java.util.Locale

/** A setting of the device that changes how the app looks. */
internal enum class Look(private val turnOn: () -> Unit, private val turnOff: () -> Unit) {
    Dark({ setDark(true) }, { setDark(false) }),
    LargeFont({ setFont("2.0") }, { setFont("1.0") }),
    RightToLeft({ setLanguage(rightToLeft.first()) }, {
        rightToLeft += rightToLeft.removeAt(0)
        setLanguage("en-US")
    }),
    Landscape({ turn(UiAutomation.ROTATION_FREEZE_90) }, { turn(UiAutomation.ROTATION_FREEZE_0) }),
    ;

    val isOn: Boolean get() = this in current

    fun <T> use(action: () -> T): T {
        current += this
        turnOn()
        return try {
            action()
        } finally {
            current -= this
            turnOff()
        }
    }

    companion object {
        private val current = mutableSetOf<Look>()

        /** To clear the data of an app also clears what the system keeps for it, such as its language. */
        fun restore() = current.forEach { it.turnOn() }
    }
}

/** All of the app, in turn: each use takes the next one. */
private val rightToLeft = mutableListOf("ar", "fa", "iw", "ur")

private fun turn(rotation: Int) {
    Phone.automation.setRotation(rotation)
}

private fun setFont(scale: String) {
    Phone.run("settings put system font_scale $scale")
}

private fun setDark(isDark: Boolean) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        Phone.run("cmd uimode night ${if (isDark) "yes" else "no"}")
    } else {
        val night = if (isDark) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO
        configure { uiMode = uiMode and Configuration.UI_MODE_NIGHT_MASK.inv() or night }
    }
}

private fun setLanguage(tag: String) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        Phone.run("cmd locale set-app-locales $APP --locales $tag")
    } else {
        configure { setLocales(LocaleList(Locale.forLanguageTag(tag))) }
    }
}

/** What the settings of the old systems call. Newer ones have commands instead. */
private fun configure(change: Configuration.() -> Unit) {
    val self = InstrumentationRegistry.getInstrumentation().context.packageName
    Phone.run("pm grant $self android.permission.CHANGE_CONFIGURATION")
    Phone.run("appops set $self WRITE_SETTINGS allow")
    val service = Class.forName("android.app.ActivityManager").getMethod("getService").invoke(null)
    val type = Class.forName("android.app.IActivityManager")
    val configuration = type.getMethod("getConfiguration").invoke(service) as Configuration
    configuration.change()
    type.getMethod("updatePersistentConfiguration", Configuration::class.java).invoke(service, configuration)
}
