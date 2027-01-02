package net.ts.taild80ca0.atlas.twa.shell

import android.content.res.ColorStateList
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ProgressBar
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import dev.hotwire.core.turbo.errors.VisitError
import dev.hotwire.core.turbo.errors.WebError
import dev.hotwire.core.turbo.webview.HotwireWebView
import dev.hotwire.navigation.destinations.HotwireDestinationDeepLink
import dev.hotwire.navigation.fragments.HotwireWebFragment
import dev.hotwire.navigation.R as HotwireR
import net.ts.taild80ca0.atlas.twa.ui.theme.AlvaColor

/** One page of the house, edge to edge: the page brings its own header and navigation. */
@HotwireDestinationDeepLink(uri = "hotwire://fragment/web")
class ShellWebFragment : HotwireWebFragment() {
    private val shell get() = requireActivity() as ShellActivity

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View =
        // The library's page view without its toolbar. The web view takes the color of this view, so a page never opens on a white flash.
        inflater.inflate(HotwireR.layout.hotwire_view, container, false).apply { background = ColorDrawable(shell.canvas) }

    /** A form sent without Turbo ("Sair") lands on the login page without asking the router first. */
    override fun onColdBootPageStarted(location: String) {
        super.onColdBootPageStarted(location)
        shell.follow(location)
    }

    override fun onWebViewAttached(webView: HotwireWebView) {
        super.onWebViewAttached(webView)
        listenToTheme(webView)
    }

    override fun onVisitRendered(location: String) {
        super.onVisitRendered(location)
        shell.onPageShown()
        navigator.session.webView.evaluateJavascript(WATCH_THEME, null)
        showKeyboardForTheFocusedField()
    }

    /** The theme changes without a request, so the page says when. Only the house's pages can, and only this. */
    private fun listenToTheme(webView: HotwireWebView) {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) return // the next page brings the new colors
        // One web view serves every page: the listener of the previous one leaves with it.
        WebViewCompat.removeWebMessageListener(webView, THEME_CHANNEL)
        WebViewCompat.addWebMessageListener(webView, THEME_CHANNEL, setOf(ShellActivity.endpoint.origin)) { _, message, _, _, _ ->
            val (theme, color) = message.data?.split(' ')?.takeIf { it.size == 2 } ?: return@addWebMessageListener
            (activity as? ShellActivity)?.paint(dark = theme != "light", color = if (color == "pink") AlvaColor.Pink else AlvaColor.Teal)
        }
    }

    /** The page focuses its field by itself (`autofocus`), but a web view only opens the keyboard after a touch. */
    private fun showKeyboardForTheFocusedField() {
        val web = navigator.session.webView
        web.evaluateJavascript("document.activeElement?.matches('input[autofocus]') === true") { focused ->
            if (focused != "true" || !isResumed) return@evaluateJavascript
            web.requestFocus()
            WindowCompat.getInsetsController(shell.window, web).show(WindowInsetsCompat.Type.ime())
        }
    }

    override fun createProgressView(location: String): View = FrameLayout(requireContext()).apply {
        setBackgroundColor(shell.canvas)
        val size = (40 * resources.displayMetrics.density).toInt()
        addView(ProgressBar(context).apply {
            indeterminateTintList = ColorStateList.valueOf(shell.accent)
            // A page that answers fast never flashes a spinner.
            alpha = 0f
            animate().alpha(1f).setStartDelay(500).setDuration(150)
        }, FrameLayout.LayoutParams(size, size, Gravity.CENTER))
    }

    override fun createErrorView(error: VisitError): View =
        shell.messageView(if (error is WebError) WebSession.NO_CONNECTION else WebSession.UNEXPECTED) {
            refresh(displayProgress = false)
        }

    private companion object {
        const val THEME_CHANNEL = "alvaShell"

        /** Put on the page by the app, which watches what the PWA already sets on `<html>`: the page knows nothing of it. */
        const val WATCH_THEME = """(() => {
            if (!window.$THEME_CHANNEL || window.alvaShellWatch) return
            const root = document.documentElement
            window.alvaShellWatch = new MutationObserver(() => $THEME_CHANNEL.postMessage(`${'$'}{root.dataset.theme} ${'$'}{root.dataset.color}`))
            window.alvaShellWatch.observe(root, { attributes: true, attributeFilter: ["data-theme", "data-color"] })
        })()"""
    }
}
