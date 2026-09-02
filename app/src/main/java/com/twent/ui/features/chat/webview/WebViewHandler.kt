package com.twent.ui.features.chat.webview

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.util.Base64
import com.twent.util.AppLogger
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.DownloadListener
import android.webkit.JavascriptInterface
import android.webkit.SslErrorHandler
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.produceState
import androidx.core.content.FileProvider
import com.twent.R
import com.twent.ui.features.chat.webview.LocalWebServer
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class WebViewHandler(private val context: Context) {

    enum class WebViewMode {
        COMPUTER, // ，needwantwideand
        WORKSPACE // used forcode/，needwant
    }

    private var filePathCallback: ValueCallback<Array<Uri>>? = null

    var urlLoadingOverrider: ((view: WebView?, request: WebResourceRequest?) -> Boolean)? = null

    var onProgressChanged: ((progress: Int) -> Unit)? = null

    @Composable
    fun observeProgress(): State<Int> {
        return produceState(initialValue = 0) {
            onProgressChanged = {
                value = it
            }
        }
    }

    var onTitleReceived: ((title: String?) -> Unit)? = null
    var onPageStarted: ((tabId: String) -> Unit)? = null
    var onPageFinished: ((tabId: String) -> Unit)? = null
    var onCanGoBackChanged: ((Boolean) -> Unit)? = null


    // viaJavaScriptinterfaceprocessBlob/Base64datadownload
    private inner class BlobDownloadInterface {
        @JavascriptInterface
        fun downloadBlob(base64Data: String, fileName: String, mimeType: String) {
            try {
                val data =
                        if (base64Data.contains(",")) {
                            base64Data.substring(base64Data.indexOf(",") + 1)
                        } else {
                            base64Data
                        }

                // decodeBase64data
                val bytes = Base64.decode(data, Base64.DEFAULT)

                // createdownloaddirectory
                val downloadsDir =
                        com.twent.util.TwentPaths.downloadsDir()

                val cleanFileName = sanitizeFileName(fileName)

                // createfile
                val file = File(downloadsDir, cleanFileName)
                FileOutputStream(file).use { it.write(bytes) }

                Handler(Looper.getMainLooper()).post {
                    Toast.makeText(context, context.getString(R.string.download_success, cleanFileName), Toast.LENGTH_SHORT).show()

                    val intent = Intent(Intent.ACTION_MEDIA_SCANNER_SCAN_FILE)
                    intent.data = Uri.fromFile(file)
                    context.sendBroadcast(intent)
                }

                // optional：openfile
                openDownloadedFile(file, mimeType)
            } catch (e: Exception) {
                AppLogger.e("WebViewHandler", "Blobdatadownloadfailed", e)
                Handler(Looper.getMainLooper()).post {
                    Toast.makeText(context, context.getString(R.string.download_failed, e.localizedMessage), Toast.LENGTH_LONG).show()
                }
            }
        }

        @JavascriptInterface
        fun log(message: String) {
            AppLogger.d("WebViewHandler", "JS: $message")
        }
    }

    fun configureWebView(webView: WebView, mode: WebViewMode, tabId: String): WebView {
        return webView.apply {
            layoutParams =
                ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )

            setLayerType(View.LAYER_TYPE_HARDWARE, null)

            webViewClient = createWebViewClient(mode, tabId)

            webChromeClient = createWebChromeClient()

            // configurationdownloadlistener
            setDownloadListener(createDownloadListener())

            // addJavaScriptinterfaceprocessBlobdownload
            addJavascriptInterface(BlobDownloadInterface(), "NativeBridge")

            // configurationWebViewsettings
            settings.apply {
                // JavaScriptsupport
                javaScriptEnabled = true
                javaScriptCanOpenWindowsAutomatically = true

                mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
                allowContentAccess = true
                allowFileAccess = true
                allowFileAccessFromFileURLs = true
                allowUniversalAccessFromFileURLs = true

                domStorageEnabled = true
                databaseEnabled = true

                // cachesettings
                cacheMode = WebSettings.LOAD_DEFAULT

                // viewsettings
                useWideViewPort = true
                loadWithOverviewMode = true

                setSupportZoom(true)
                builtInZoomControls = true
                displayZoomControls = false

                // encodesettings
                defaultTextEncodingName = "UTF-8"

                userAgentString = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36 Edg/120.0.0.0 TwentWebView/1.0"
            }

            injectBlobDownloadHelper(this)
        }
    }

    // createWebViewClient
    private fun createWebViewClient(mode: WebViewMode, tabId: String): WebViewClient {
        return object : WebViewClient() {
            override fun onPageStarted(view: WebView?, url: String?, favicon: android.graphics.Bitmap?) {
                super.onPageStarted(view, url, favicon)
                onPageStarted?.invoke(tabId)
            }
            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                onPageFinished?.invoke(tabId)

                view?.let { injectBlobDownloadHelper(it) }

                if (mode == WebViewMode.WORKSPACE) {
                    view?.let { injectWorkspaceCorsProxyHelper(it) }
                }

                onCanGoBackChanged?.invoke(view?.canGoBack() == true)

                // --- Mobile UX hardening injection for any loaded page ---
                view?.evaluateJavascript(
                    """
                    (function() {
                        try {
                            // viewport-fit=cover
                            var vp = document.querySelector('meta[name="viewport"]');
                            if (!vp) { vp = document.createElement('meta'); vp.name='viewport'; document.head.appendChild(vp); }
                            if (vp.content.indexOf('viewport-fit') === -1) vp.content += ', viewport-fit=cover';
                            if (vp.content.indexOf('width=device-width') === -1) vp.content = 'width=device-width, initial-scale=1, viewport-fit=cover';
                            // theme-color if missing
                            if (!document.querySelector('meta[name="theme-color"]')) {
                                var tc=document.createElement('meta'); tc.name='theme-color'; tc.content='#282c34'; document.head.appendChild(tc);
                            }
                            var s=document.createElement('style');
                            s.textContent="*{ -webkit-tap-highlight-color:transparent } html,body{ overscroll-behavior:none; touch-action:manipulation } html{ --safe-top:env(safe-area-inset-top,0px); --safe-bottom:env(safe-area-inset-bottom,0px) } body{ padding-top:var(--safe-top); padding-bottom:var(--safe-bottom) } input,textarea,select{ font-size:16px !important } button,a{ touch-action:manipulation; -webkit-user-select:none; user-select:none } @media(hover:hover) and (pointer:fine){} ";
                            document.head.appendChild(s);
                        } catch(e){}
                    })();
                    """.trimIndent(),
                    null
                )

                if (mode == WebViewMode.COMPUTER) {
                    if (url != null && !url.startsWith("http://localhost:${LocalWebServer.COMPUTER_PORT}")) {
                        // Previously forced width=1024 (desktop squeeze) — now keep responsive for mobile UX.
                        // Only inject viewport-fit if missing; do NOT force 1024.
                        view?.evaluateJavascript(
                            """
                        (function() {
                            var meta = document.querySelector('meta[name="viewport"]');
                            if (!meta) {
                                meta = document.createElement('meta');
                                meta.setAttribute('name', 'viewport');
                                document.getElementsByTagName('head')[0].appendChild(meta);
                            }
                            if (meta.getAttribute('content').indexOf('viewport-fit') === -1) {
                                meta.setAttribute('content', meta.getAttribute('content') + ', viewport-fit=cover');
                            }
                        })();
                        """.trimIndent(),
                            null
                        )
                    }
                }
            }

            override fun shouldOverrideUrlLoading(
                view: WebView?,
                request: WebResourceRequest?
            ): Boolean {
                return urlLoadingOverrider?.invoke(view, request)
                    ?: super.shouldOverrideUrlLoading(view, request)
            }

            // processSSLerror
            override fun onReceivedSslError(
                    view: WebView?,
                    handler: SslErrorHandler?,
                    error: android.net.http.SslError?
            ) {
                val builder = android.app.AlertDialog.Builder(context)
                var message = context.getString(R.string.webview_ssl_cert_error)
                val errorDetail =
                        when (error?.primaryError) {
                            android.net.http.SslError.SSL_UNTRUSTED ->
                                    context.getString(R.string.webview_ssl_error_untrusted)
                            android.net.http.SslError.SSL_EXPIRED ->
                                    context.getString(R.string.webview_ssl_error_expired)
                            android.net.http.SslError.SSL_IDMISMATCH ->
                                    context.getString(R.string.webview_ssl_error_idmismatch)
                            android.net.http.SslError.SSL_NOTYETVALID ->
                                    context.getString(R.string.webview_ssl_error_notyetvalid)
                            android.net.http.SslError.SSL_DATE_INVALID ->
                                    context.getString(R.string.webview_ssl_error_date_invalid)
                            else -> context.getString(R.string.webview_ssl_error_unknown)
                        }
                message += "\n\n" + errorDetail
                message += "\n\n" + (error?.url ?: "")

                builder.setTitle(context.getString(R.string.webview_security_warning_title))
                builder.setMessage(message)

                builder.setPositiveButton(context.getString(R.string.continue_action)) { _, _ ->
                    handler?.proceed()
                }
                builder.setNegativeButton(context.getString(R.string.cancel)) { _, _ -> handler?.cancel() }

                Handler(Looper.getMainLooper()).post { builder.create().show() }
            }

            override fun shouldInterceptRequest(
                    view: WebView?,
                    request: WebResourceRequest?
            ): WebResourceResponse? {
                if (request?.url?.scheme == "http" || request?.url?.scheme == "https") {
                    val url = request.url.toString()
                    if (url.contains("localhost") || url.contains("127.0.0.1")) {
                        return super.shouldInterceptRequest(view, request)
                    }
                }
                return super.shouldInterceptRequest(view, request)
            }
        }
    }

    // createWebChromeClient
    private fun createWebChromeClient(): WebChromeClient {
        return object : WebChromeClient() {
            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                super.onProgressChanged(view, newProgress)
                onProgressChanged?.invoke(newProgress)
            }

            override fun onReceivedTitle(view: WebView?, title: String?) {
                super.onReceivedTitle(view, title)
                onTitleReceived?.invoke(title)
            }

            // processfileselect
            override fun onShowFileChooser(
                    webView: WebView?,
                    filePathCallback: ValueCallback<Array<Uri>>?,
                    fileChooserParams: FileChooserParams?
            ): Boolean {
                // savecallbackreference
                this@WebViewHandler.filePathCallback?.onReceiveValue(null)
                this@WebViewHandler.filePathCallback = filePathCallback

                try {
                    // createfileselectIntent
                    val intent =
                            fileChooserParams?.createIntent()
                                    ?: Intent(Intent.ACTION_GET_CONTENT).apply {
                                        addCategory(Intent.CATEGORY_OPENABLE)
                                        type = "*/*"
                                    }

                    if (fileChooserParams?.mode == FileChooserParams.MODE_OPEN_MULTIPLE) {
                        intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
                    }

                    val chooserIntent =
                            Intent.createChooser(intent, context.getString(R.string.webview_choose_file))

                    onFileChooserRequest?.invoke(chooserIntent) { resultCode, data ->
                        handleFileChooserResult(resultCode, data)
                    }

                    return true
                } catch (e: Exception) {
                    AppLogger.e("WebViewHandler", "noneopenfileselect", e)
                    filePathCallback?.onReceiveValue(null)
                    this@WebViewHandler.filePathCallback = null
                    return false
                }
            }

            // processpermissionrequest
            override fun onPermissionRequest(request: android.webkit.PermissionRequest?) {
                request?.grant(request.resources)
            }
        }
    }

    // createdownloadlistener
    private fun createDownloadListener(): DownloadListener {
        return DownloadListener { url, userAgent, contentDisposition, mimetype, contentLength ->
            try {
                // checkyesnoyesBlob URL
                if (url.startsWith("blob:")) {
                    injectBlobDownloaderScript(url)
                    return@DownloadListener
                }

                handleRegularDownload(url, userAgent, contentDisposition, mimetype, contentLength)
            } catch (e: Exception) {
                AppLogger.e("WebViewHandler", "downloadfailed: ${e.message}", e)
                Toast.makeText(context, context.getString(R.string.download_failed, e.message), Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun handleRegularDownload(
            url: String,
            userAgent: String,
            contentDisposition: String?,
            mimetype: String,
            contentLength: Long
    ) {
        try {
            var filename =
                    contentDisposition?.let { parseFilename(it) } ?: url.substringAfterLast('/')

            if (filename.isNullOrEmpty() || filename == "/") {
                filename = "download_${System.currentTimeMillis()}"
                when (mimetype) {
                    "application/pdf" -> filename += ".pdf"
                    "image/jpeg" -> filename += ".jpg"
                    "image/png" -> filename += ".png"
                    "text/html" -> filename += ".html"
                    "application/zip" -> filename += ".zip"
                    "application/vnd.android.package-archive" -> filename += ".apk"
                    else -> filename += determineExtensionFromMimeType(mimetype)
                }
            }

            filename = sanitizeFileName(filename)

            // usingDownloadManagerprocessdownload
            val request = android.app.DownloadManager.Request(Uri.parse(url))

            // settingsdownloadparameters
            request.setMimeType(mimetype)
            request.addRequestHeader("User-Agent", userAgent)
            request.setTitle(filename)
            request.setDescription(context.getString(R.string.download_file_description))
            request.setNotificationVisibility(
                    android.app.DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED
            )

            val cookieManager = CookieManager.getInstance()
            val cookie = cookieManager.getCookie(url)
            if (cookie != null) {
                request.addRequestHeader("Cookie", cookie)
            }

            request.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, filename)

            // getdownloadmanagerservice
            val downloadManager =
                    context.getSystemService(Context.DOWNLOAD_SERVICE) as
                            android.app.DownloadManager

            val downloadId = downloadManager.enqueue(request)

            // showdownloadstartmessage
            Toast.makeText(context, context.getString(R.string.download_start, filename), Toast.LENGTH_SHORT).show()

            val onDownloadComplete =
                    object : android.content.BroadcastReceiver() {
                        override fun onReceive(context: Context, intent: Intent) {
                            val id =
                                    intent.getLongExtra(
                                            android.app.DownloadManager.EXTRA_DOWNLOAD_ID,
                                            -1
                                    )
                            if (id == downloadId) {
                                val query =
                                        android.app.DownloadManager.Query()
                                                .setFilterById(downloadId)
                                val cursor = downloadManager.query(query)

                                if (cursor.moveToFirst()) {
                                    val columnIndex =
                                            cursor.getColumnIndex(
                                                    android.app.DownloadManager.COLUMN_STATUS
                                            )
                                    if (columnIndex >= 0) {
                                        val status = cursor.getInt(columnIndex)
                                        if (status == android.app.DownloadManager.STATUS_SUCCESSFUL
                                        ) {
                                            // getfile path
                                            val uriColumnIndex =
                                                    cursor.getColumnIndex(
                                                            android.app.DownloadManager
                                                                    .COLUMN_LOCAL_URI
                                                    )
                                            if (uriColumnIndex >= 0) {
                                                val uriString = cursor.getString(uriColumnIndex)
                                                if (uriString != null) {
                                                    val fileUri = Uri.parse(uriString)
                                                    Toast.makeText(
                                                                    context,
                                                                    context.getString(R.string.download_complete, filename),
                                                                    Toast.LENGTH_SHORT
                                                            )
                                                            .show()
                                                }
                                            }
                                        } else {
                                            Toast.makeText(
                                                            context,
                                                            context.getString(R.string.download_incomplete, filename),
                                                            Toast.LENGTH_SHORT
                                                    )
                                                    .show()
                                        }
                                    }
                                }
                                cursor.close()

                                context.unregisterReceiver(this)
                            }
                        }
                    }

            context.registerReceiver(
                    onDownloadComplete,
                    android.content.IntentFilter(
                            android.app.DownloadManager.ACTION_DOWNLOAD_COMPLETE
                    )
            )
        } catch (e: Exception) {
            throw e
        }
    }

    private fun injectBlobDownloadHelper(webView: WebView) {
        val js =
                """
        if (!window.blobDownloaderInjected) {
            window.blobDownloaderInjected = true;
            
            document.addEventListener('click', function(e) {
                const a = e.target.closest('a');
                if (a && a.href && a.href.startsWith('blob:')) {
                    e.preventDefault();
                    downloadBlobUrl(a.href, a.download || 'download_' + Date.now());
                    return false;
                }
            });
            
            // listencustomdownloadevent
            window.addEventListener('download-blob', function(e) {
                if (e.detail && e.detail.url && e.detail.url.startsWith('blob:')) {
                    downloadBlobUrl(e.detail.url, e.detail.filename || 'download_' + Date.now());
                }
            });
            
            window.downloadBlobUrl = function(blobUrl, filename) {
                try {
                    NativeBridge.log('currentlydownloadBlob: ' + blobUrl + ', file: ' + filename);
                    
                    // getBlobdata
                    fetch(blobUrl)
                        .then(response => response.blob())
                        .then(blob => {
                            const reader = new FileReader();
                            reader.onload = function() {
                                NativeBridge.downloadBlob(reader.result, filename, blob.type);
                            };
                            reader.onerror = function() {
                                NativeBridge.log('Blobfailed: ' + reader.error);
                            };
                            reader.readAsDataURL(blob);
                        })
                        .catch(error => {
                            NativeBridge.log('getBlobdatafailed: ' + error);
                        });
                } catch (error) {
                    NativeBridge.log('downloadBlobthroughoutwrong: ' + error);
                }
            };
        }
        """.trimIndent()

        webView.evaluateJavascript(js, null)
    }

    private fun injectWorkspaceCorsProxyHelper(webView: WebView) {
        val js =
            """
        (function() {
            if (window.__twentCorsProxyInjected) { return; }
            window.__twentCorsProxyInjected = true;
            const proxyBase = 'http://localhost:${LocalWebServer.WORKSPACE_PORT}/api/proxy?url=';
            function shouldProxy(url) {
                try {
                    const resolved = new URL(url, window.location.href);
                    if (resolved.protocol !== 'http:' && resolved.protocol !== 'https:') return false;
                    if (resolved.hostname === 'localhost' || resolved.hostname === '127.0.0.1') return false;
                    return true;
                } catch (e) {
                    return false;
                }
            }
            function toProxyUrl(url) {
                const resolved = new URL(url, window.location.href);
                return proxyBase + encodeURIComponent(resolved.toString());
            }

            const originalFetch = window.fetch.bind(window);
            window.fetch = function(input, init) {
                try {
                    if (input instanceof Request && shouldProxy(input.url)) {
                        const proxyRequest = new Request(toProxyUrl(input.url), input);
                        return originalFetch(proxyRequest);
                    }
                    if (typeof input === 'string' && shouldProxy(input)) {
                        return originalFetch(toProxyUrl(input), init);
                    }
                } catch (e) {}
                return originalFetch(input, init);
            };

            const originalOpen = XMLHttpRequest.prototype.open;
            XMLHttpRequest.prototype.open = function(method, url, async, user, password) {
                try {
                    if (shouldProxy(url)) {
                        url = toProxyUrl(url);
                    }
                } catch (e) {}
                return originalOpen.call(this, method, url, async !== undefined ? async : true, user, password);
            };
        })();
        """.trimIndent()

        webView.evaluateJavascript(js, null)
    }

    private fun injectBlobDownloaderScript(blobUrl: String) {
        val webView = currentWebView ?: return
        val timestamp = System.currentTimeMillis()
        val filename = "download_$timestamp"

        val js =
                """
        (function() {
            try {
                fetch('$blobUrl')
                    .then(response => response.blob())
                    .then(blob => {
                        const reader = new FileReader();
                        reader.onload = function() {
                            NativeBridge.downloadBlob(reader.result, '$filename', blob.type);
                        };
                        reader.readAsDataURL(blob);
                    })
                    .catch(error => {
                        NativeBridge.log('getBlobdatafailed: ' + error);
                    });
            } catch(error) {
                NativeBridge.log('downloadBlobthroughoutwrong: ' + error);
            }
        })();
        """.trimIndent()

        webView.evaluateJavascript(js, null)
    }

    private fun parseFilename(contentDisposition: String): String? {
        try {
            val filenamePattern =
                    "filename\\s*=\\s*\"?([^\";]*)\"?".toRegex(RegexOption.IGNORE_CASE)
            val match = filenamePattern.find(contentDisposition)
            return match?.groupValues?.get(1)?.trim()
        } catch (e: Exception) {
            AppLogger.e("WebViewHandler", "parsefileoutwrong: ${e.message}")
            return null
        }
    }

    private fun determineExtensionFromMimeType(mimeType: String): String {
        return when {
            mimeType.startsWith("image/") -> {
                val subType = mimeType.substringAfter("/")
                ".$subType"
            }
            mimeType.startsWith("audio/") -> {
                val subType = mimeType.substringAfter("/")
                ".$subType"
            }
            mimeType.startsWith("video/") -> {
                val subType = mimeType.substringAfter("/")
                ".$subType"
            }
            mimeType.contains("javascript") -> ".js"
            mimeType.contains("json") -> ".json"
            mimeType.contains("xml") -> ".xml"
            mimeType.contains("csv") -> ".csv"
            mimeType.contains("plain") -> ".txt"
            else -> ".bin"
        }
    }

    private fun sanitizeFileName(fileName: String): String {
        val sanitized = fileName.replace("[\\\\/:*?\"<>|]".toRegex(), "_")
        return if (sanitized.isBlank()) {
            "download_${SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(Date())}"
        } else {
            sanitized
        }
    }

    private fun openDownloadedFile(file: File, mimeType: String) {
        try {
            val uri =
                    FileProvider.getUriForFile(
                            context,
                            context.applicationContext.packageName + ".fileprovider",
                            file
                    )

            val intent = Intent(Intent.ACTION_VIEW)
            intent.setDataAndType(uri, mimeType)
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)

            context.startActivity(intent)
        } catch (e: Exception) {
            AppLogger.e("WebViewHandler", "noneopenfile", e)
        }
    }

    // processfileselectresult
    fun handleFileChooserResult(resultCode: Int, data: Intent?) {
        if (resultCode == android.app.Activity.RESULT_OK && data != null) {
            val results =
                    when {
                        data.clipData != null -> {
                            val clipData = data.clipData!!
                            Array(clipData.itemCount) { i -> clipData.getItemAt(i).uri }
                        }
                        data.data != null -> arrayOf(data.data!!)
                        else -> arrayOf()
                    }
            filePathCallback?.onReceiveValue(results)
        } else {
            filePathCallback?.onReceiveValue(null)
        }
        filePathCallback = null
    }

    // externalcallbackinterface，used forprocessfileselectrequest
    var onFileChooserRequest: ((Intent, (Int, Intent?) -> Unit) -> Unit)? = null

    var currentWebView: WebView? = null
}
