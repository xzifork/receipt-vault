package com.receiptvault.app.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log

/** "Update": Google Play services in the Play Store. */
fun openPlayServicesUpdate(context: Context) =
    openPage(context, "https://play.google.com/store/apps/details?id=com.google.android.gms")

/** "Open download page": the app's latest release, in the browser. */
fun openDownloadPage(context: Context) = openPage(context, "https://github.com/xzifork/receipt-vault/releases/latest")

/** Another app opens [url]; this app has no internet access. A phone without one that can does nothing. */
private fun openPage(context: Context, url: String) {
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
    } catch (e: ActivityNotFoundException) {
        Log.w("OpenWebPages", "No app can open a web page", e)
    }
}
