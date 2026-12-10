package com.example.ui.screens.menu

import android.os.Handler
import android.os.Looper
import android.view.ViewGroup
import android.webkit.WebView
import android.webkit.WebViewClient
import java.lang.ref.WeakReference

internal class SurveyWebViewLifecycleController(
    private val destroyAction: (WebView) -> Unit = ::defaultReleaseWebView
) {
    private val lock = Any()
    private var activeWebView: WebView? = null
    private val releasedRefs = mutableListOf<WeakReference<WebView>>()

    fun attach(webView: WebView) {
        val staleToRelease: WebView?
        synchronized(lock) {
            pruneReleasedRefsLocked()
            staleToRelease = activeWebView?.takeIf { it !== webView }
            releasedRefs.removeAll { it.get() === webView }
            activeWebView = webView
        }
        if (staleToRelease != null) {
            release(staleToRelease)
        }
    }

    fun isActiveWebView(view: WebView?): Boolean {
        if (view == null) return false
        synchronized(lock) {
            pruneReleasedRefsLocked()
            return activeWebView === view && releasedRefs.none { it.get() === view }
        }
    }

    fun canGoBack(): Boolean {
        val current = activeIfNotReleased() ?: return false
        return runCatching { current.canGoBack() }.getOrDefault(false)
    }

    fun goBackIfPossible(): Boolean {
        val current = activeIfNotReleased() ?: return false
        val canGo = runCatching { current.canGoBack() }.getOrDefault(false)
        if (!canGo) return false
        return runCatching {
            current.goBack()
            true
        }.getOrDefault(false)
    }

    fun reloadIfActive(): Boolean {
        val current = activeIfNotReleased() ?: return false
        return runCatching {
            current.reload()
            true
        }.getOrDefault(false)
    }

    fun release(webView: WebView?) {
        if (webView == null) return
        val shouldRelease = synchronized(lock) {
            pruneReleasedRefsLocked()
            val alreadyReleased = releasedRefs.any { it.get() === webView }
            if (alreadyReleased) {
                false
            } else {
                releasedRefs.add(WeakReference(webView))
                if (activeWebView === webView) {
                    activeWebView = null
                }
                true
            }
        }
        if (shouldRelease) {
            destroyAction(webView)
        }
    }

    fun releaseCurrent() {
        val current = synchronized(lock) { activeWebView }
        release(current)
    }

    private fun activeIfNotReleased(): WebView? {
        synchronized(lock) {
            pruneReleasedRefsLocked()
            val current = activeWebView ?: return null
            return if (releasedRefs.any { it.get() === current }) null else current
        }
    }

    private fun pruneReleasedRefsLocked() {
        val iterator = releasedRefs.iterator()
        while (iterator.hasNext()) {
            if (iterator.next().get() == null) {
                iterator.remove()
            }
        }
    }
}

private object InertWebViewClient : WebViewClient()

internal fun defaultReleaseWebView(webView: WebView) {
    val performRelease = {
        runCatching { webView.stopLoading() }
        runCatching { webView.onPause() }
        runCatching { webView.clearFormData() }
        runCatching { webView.clearHistory() }
        runCatching { webView.clearCache(true) }
        runCatching { webView.webChromeClient = null }
        runCatching { webView.webViewClient = InertWebViewClient }
        runCatching { (webView.parent as? ViewGroup)?.removeView(webView) }
        runCatching { webView.removeAllViews() }
        runCatching { webView.destroy() }
    }
    if (Looper.myLooper() == Looper.getMainLooper()) {
        performRelease()
    } else {
        Handler(Looper.getMainLooper()).post { performRelease() }
    }
}
