package com.ffmap.app.ui

import android.annotation.SuppressLint
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner

/**
 * Bridges the bundled Leaflet page and Compose. All WebView calls are routed
 * to the main thread; the JavaScript bridge itself calls in on a binder-like
 * background thread.
 */
class MapController {
    private var webView: WebView? = null
    private var ready = false
    private var pendingContent: Pair<String, Boolean>? = null
    private var pendingVehicle: Pair<String, Boolean>? = null
    private var pendingPickMode: Boolean? = null
    private var pendingInsets: Pair<Float, Float>? = null
    private val handler = Handler(Looper.getMainLooper())

    var onRouteClick: (String) -> Unit = {}
    var onMapClick: (Double, Double) -> Unit = { _, _ -> }

    fun attach(view: WebView) {
        webView = view
        ready = false
    }

    fun detach() {
        webView = null
        ready = false
    }

    fun setContent(json: String, fit: Boolean) {
        pendingContent = json to fit
        if (ready) evaluate("window.FFMap.setContent($json, $fit);")
    }

    fun setVehicle(json: String, follow: Boolean) {
        pendingVehicle = json to follow
        if (ready) evaluate("window.FFMap.setVehicle($json, $follow);")
    }

    fun setPickMode(enabled: Boolean) {
        pendingPickMode = enabled
        if (ready) evaluate("window.FFMap.setPickMode($enabled);")
    }

    /**
     * Amount of the WebView hidden by the top card and the bottom panel, in
     * CSS pixels (which equal density-independent pixels in an Android
     * WebView). The map uses these values as fitBounds padding.
     */
    fun setInsets(topCss: Float, bottomCss: Float) {
        pendingInsets = topCss to bottomCss
        if (ready) evaluate("window.FFMap.setInsets($topCss, $bottomCss);")
    }

    fun centerVehicle() {
        if (ready) evaluate("window.FFMap.centerVehicle();")
    }

    fun fitRoutes() {
        if (ready) evaluate("window.FFMap.fitRoutes();")
    }

    fun zoomIn() {
        if (ready) evaluate("window.FFMap.zoomBy(1);")
    }

    fun zoomOut() {
        if (ready) evaluate("window.FFMap.zoomBy(-1);")
    }

    fun onJsReady() {
        handler.post {
            if (webView == null) return@post
            ready = true
            flush()
        }
    }

    fun onJsRouteClick(id: String) {
        handler.post { onRouteClick(id) }
    }

    fun onJsMapClick(lat: Double, lng: Double) {
        handler.post { onMapClick(lat, lng) }
    }

    private fun flush() {
        pendingContent?.let { (json, fit) -> evaluate("window.FFMap.setContent($json, $fit);") }
        pendingVehicle?.let { (json, follow) -> evaluate("window.FFMap.setVehicle($json, $follow);") }
        pendingInsets?.let { (top, bottom) -> evaluate("window.FFMap.setInsets($top, $bottom);") }
        pendingPickMode?.let { evaluate("window.FFMap.setPickMode($it);") }
    }

    private fun evaluate(script: String) {
        if (!ready) return
        val view = webView ?: return
        runCatching { view.evaluateJavascript(script, null) }
    }
}

class MapBridge(private val controller: MapController) {
    @JavascriptInterface
    fun onReady() {
        controller.onJsReady()
    }

    @JavascriptInterface
    fun onRouteClick(id: String) {
        controller.onJsRouteClick(id)
    }

    @JavascriptInterface
    fun onMapClick(lat: Double, lng: Double) {
        controller.onJsMapClick(lat, lng)
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun RouteMapView(
    controller: MapController,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val webView = remember {
        WebView(context).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
            setBackgroundColor(Color.parseColor("#E7EDF5"))
            isVerticalScrollBarEnabled = false
            isHorizontalScrollBarEnabled = false
            isLongClickable = false
            setOnLongClickListener { true }
            settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                allowFileAccess = true
                allowContentAccess = false
                setSupportZoom(false)
                builtInZoomControls = false
                displayZoomControls = false
                mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                cacheMode = WebSettings.LOAD_DEFAULT
                userAgentString = "$userAgentString FFmap/1.0"
            }
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                    // The map page is entirely local; never navigate to web pages.
                    return !request.url.toString().startsWith("file:///android_asset/map/")
                }

                @Deprecated("Deprecated in Java")
                override fun shouldOverrideUrlLoading(view: WebView, url: String?): Boolean {
                    return !(url ?: "").startsWith("file:///android_asset/map/")
                }
            }
            controller.attach(this)
            addJavascriptInterface(MapBridge(controller), "FFMapBridge")
            loadUrl("file:///android_asset/map/map.html")
        }
    }

    AndroidView(
        factory = { webView },
        modifier = modifier.fillMaxSize(),
        update = { },
    )

    DisposableEffect(lifecycleOwner, webView) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> webView.onResume()
                Lifecycle.Event.ON_PAUSE -> webView.onPause()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            controller.detach()
            runCatching { webView.removeJavascriptInterface("FFMapBridge") }
            runCatching { webView.destroy() }
        }
    }
}
