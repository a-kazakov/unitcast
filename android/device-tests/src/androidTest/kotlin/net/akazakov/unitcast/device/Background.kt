package net.akazakov.unitcast.device

import android.app.Activity

/**
 * An empty screen behind the app. Otherwise the launcher would come up whenever the app ends. It turns the screen
 * upright, and Android can forget to turn it back for an app that starts at the same moment.
 */
class Background : Activity()
