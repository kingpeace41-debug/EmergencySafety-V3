package com.example.emergencysafety

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.webkit.WebResourceRequest
import android.widget.Toast

internal val openStreetMapCopyright: Uri = Uri.parse("https://www.openstreetmap.org/copyright")

internal fun openAttributionLink(context: Context, uri: Uri) {
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, uri))
    } catch (_: ActivityNotFoundException) {
        Toast.makeText(context, "Lisans bağlantısını açacak uygulama bulunamadı.", Toast.LENGTH_SHORT).show()
    }
}

internal fun handleMapAttribution(context: Context, request: WebResourceRequest): Boolean {
    if (request.isForMainFrame && request.hasGesture() && request.url == openStreetMapCopyright) {
        openAttributionLink(context, openStreetMapCopyright)
    }
    return true
}
