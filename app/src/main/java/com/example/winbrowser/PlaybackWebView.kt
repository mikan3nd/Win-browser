package com.mikan3nd.winbrowser

import android.content.Context
import android.view.View
import android.webkit.WebView

/** WebView that can remain logically visible while the activity is backgrounded. */
class PlaybackWebView(
    context: Context,
    private val keepVisibleInBackground: () -> Boolean
) : WebView(context) {
    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(if (keepVisibleInBackground()) View.VISIBLE else visibility)
    }
}
