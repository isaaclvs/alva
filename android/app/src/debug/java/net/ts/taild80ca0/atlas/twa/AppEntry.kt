package net.ts.taild80ca0.atlas.twa

import android.app.Activity
import net.ts.taild80ca0.atlas.twa.shell.ShellActivity

/**
 * The screen the launcher icon, the shortcuts and the widgets open. The development build opens the
 * Rails pages (docs/adr/0002-android-hibrido-com-hotwire-native.md); release still opens [MainActivity].
 */
object AppEntry {
    val activity: Class<out Activity> = ShellActivity::class.java
}
