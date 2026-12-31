package dev.aichan.companion.stage

import android.annotation.SuppressLint
import android.content.Context
import android.os.SystemClock
import android.util.Log
import android.view.ViewGroup.LayoutParams
import android.webkit.ConsoleMessage
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.webkit.WebMessageCompat
import androidx.webkit.WebViewAssetLoader
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import dev.aichan.companion.R

private const val PAGE = "${CharacterPacks.ORIGIN}/assets/web/index.html"
private const val MAX_REBUILDS = 3
private const val CRASH_WINDOW_MS = 60_000L

/** The crashes that still count, with the one at [now]. */
internal fun recentCrashes(earlier: List<Long>, now: Long) = earlier.filter { now - it < CRASH_WINDOW_MS } + now

/** Whether to stop making new WebViews and let the user decide. */
internal fun tooManyCrashes(recent: List<Long>) = recent.size > MAX_REBUILDS

/** The character, drawn by the bundled stage page. One [controller] per view. */
@Composable
fun StageView(controller: StageController, modifier: Modifier = Modifier, background: Color = Color.Transparent) {
    // Bumped to replace a WebView whose renderer process died.
    var generation by remember { mutableIntStateOf(0) }
    var crashes by remember { mutableStateOf(emptyList<Long>()) }
    if (tooManyCrashes(crashes)) {
        Box(modifier.clickable(role = Role.Button) { crashes = emptyList() }, contentAlignment = Alignment.Center) {
            Text(stringResource(R.string.stage_failed), color = MaterialTheme.colorScheme.onSurface, textAlign = TextAlign.Center)
        }
        return
    }
    key(generation, controller) {
        var view by remember { mutableStateOf<WebView?>(null) }
        // Stops drawing while the screen is hidden. The page keeps its state, and calls still reach it.
        LifecycleStartEffect(view) {
            view?.onResume()
            onStopOrDispose { view?.onPause() }
        }
        AndroidView(
            // Until its page draws, a WebView paints its background over everything it is not clipped from.
            modifier = modifier.clipToBounds(),
            factory = { context ->
                stageWebView(context, controller) {
                    crashes = recentCrashes(crashes, SystemClock.elapsedRealtime())
                    generation++
                }.also { view = it }
            },
            update = { it.setBackgroundColor(background.toArgb()) },
            onRelease = {
                view = null
                controller.detach(it.tag)
                it.destroy()
            },
        )
    }
}

@SuppressLint("SetJavaScriptEnabled") // only runs our bundled page; every other request is refused below
private fun stageWebView(context: Context, controller: StageController, onGone: () -> Unit): WebView {
    val downloads = CharacterPacks.downloadDir(context).apply { mkdirs() }
    val assets = WebViewAssetLoader.Builder()
        .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(context))
        .addPathHandler("/${CharacterPacks.DOWNLOADS}/", WebViewAssetLoader.InternalStoragePathHandler(context, downloads))
        .build()
    return WebView(context).apply {
        layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
        settings.javaScriptEnabled = true
        settings.allowFileAccess = false
        settings.allowContentAccess = false
        webChromeClient = object : WebChromeClient() {
            override fun onConsoleMessage(message: ConsoleMessage): Boolean {
                Log.i("Stage", "${message.messageLevel()} ${message.message()}")
                return true
            }
        }
        webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest) =
                assets.shouldInterceptRequest(request.url)
                    ?: WebResourceResponse("text/plain", null, 403, "Blocked", emptyMap(), null)

            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = true

            override fun onPageFinished(view: WebView, url: String) = controller.onReady()

            override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                onGone()
                return true
            }
        }
        val run: (String) -> Unit = { script -> post { evaluateJavascript(script, null) } }
        tag = run
        controller.attach(run)
        // One way, text only, and only for our own page. Without it (a very old WebView) she still reacts, unheard.
        if (WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) {
            WebViewCompat.addWebMessageListener(this, "stageEvents", setOf(CharacterPacks.ORIGIN)) { _, message, origin, isMainFrame, _ ->
                if (isMainFrame && origin.toString() == CharacterPacks.ORIGIN && message.type == WebMessageCompat.TYPE_STRING) {
                    controller.onMessage(message.data)
                }
            }
        }
        loadUrl(PAGE)
    }
}
