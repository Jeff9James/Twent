package com.twent.core.tools.javascript

import android.content.Context
import com.twent.util.AppLogger

private const val TAG = "JsAssetLoader"

/**
 *
 * @param context Androidcontext
 * @return UINode.js codecontentstring
 */
fun loadUINodeJs(context: Context): String {
    return try {
        val inputStream = context.assets.open("js/UINode.js")
        val size = inputStream.available()
        val buffer = ByteArray(size)
        inputStream.read(buffer)
        inputStream.close()
        String(buffer)
    } catch (e: Exception) {
        AppLogger.e(TAG, "Error loading UINode.js: ${e.message}", e)
        ""
    }
}

/**
 *
 * @param context Androidcontext
 * @return AndroidUtils.js codecontentstring
 */
fun loadAndroidUtilsJs(context: Context): String {
    return try {
        val inputStream = context.assets.open("js/AndroidUtils.js")
        val size = inputStream.available()
        val buffer = ByteArray(size)
        inputStream.read(buffer)
        inputStream.close()
        String(buffer)
    } catch (e: Exception) {
        AppLogger.e(TAG, "Error loading AndroidUtils.js: ${e.message}", e)
        ""
    }
}

/**
 *
 * @param context Androidcontext
 * @return OkHttp3.js codecontentstring
 */
fun loadOkHttp3Js(context: Context): String {
    return try {
        val inputStream = context.assets.open("js/OkHttp3.js")
        val size = inputStream.available()
        val buffer = ByteArray(size)
        inputStream.read(buffer)
        inputStream.close()
        String(buffer)
    } catch (e: Exception) {
        AppLogger.e(TAG, "Error loading OkHttp3.js: ${e.message}", e)
        ""
    }
}
