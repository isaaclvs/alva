package net.ts.taild80ca0.atlas.twa

import android.app.Activity

/** The screen the launcher icon, the shortcuts and the widgets open. Debug has its own (the Hotwire shell). */
object AppEntry {
    val activity: Class<out Activity> = MainActivity::class.java
}
