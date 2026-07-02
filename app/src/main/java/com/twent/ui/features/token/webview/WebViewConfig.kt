package com.twent.ui.features.token.webview

import android.annotation.SuppressLint
import android.content.Context
import android.os.Build
import com.twent.util.AppLogger
import android.view.MotionEvent
import android.view.ViewGroup
import android.webkit.ConsoleMessage
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient

/** WebViewconfigurationrelatedtoolclass */
object WebViewConfig {
    @SuppressLint("SetJavaScriptEnabled", "ClickableViewAccessibility")
    fun createWebView(context: Context): WebView {
        // Initialize the WebView
        return WebView(context).apply {
            // Configure WebView settings
            settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                databaseEnabled = true
                setSupportMultipleWindows(true)
                javaScriptCanOpenWindowsAutomatically = true
                allowContentAccess = false
                allowFileAccess = false
                loadWithOverviewMode = true
                useWideViewPort = true

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                    mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_NEVER_ALLOW
                }

                setSupportMultipleWindows(true)
                javaScriptCanOpenWindowsAutomatically = true

                userAgentString = "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36"

                setSupportZoom(true)
                builtInZoomControls = true
                displayZoomControls = false

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    try {
                        safeBrowsingEnabled = true
                    } catch (e: AbstractMethodError) {
                        AppLogger.w("WebViewConfig", "Safe browsing not supported on this WebView implementation: ${e.message}")
                    } catch (e: NoSuchMethodError) {
                        AppLogger.w("WebViewConfig", "Safe browsing method missing on this WebView implementation: ${e.message}")
                    } catch (e: Throwable) {
                        AppLogger.w("WebViewConfig", "Failed to enable safe browsing: ${e.message}")
                    }
                }
            }

            // configurationCookie
            val cookieManager = CookieManager.getInstance()
            cookieManager.setAcceptCookie(true)
            cookieManager.setAcceptThirdPartyCookies(this, true)

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
            }

            // Enable WebView debugging ONLY in debug builds (avoids Chrome DevTools
            // inspecting production WebViews and leaking sensitive data)
            if (com.twent.BuildConfig.DEBUG) {
                WebView.setWebContentsDebuggingEnabled(true)
            }

            isNestedScrollingEnabled = true

            layoutParams =
                    ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT
                    )

            setOnTouchListener {
                v, event ->
                when (event.action) {
                    MotionEvent.ACTION_DOWN -> requestDisallowInterceptTouchEvent(true)
                    MotionEvent.ACTION_UP -> requestDisallowInterceptTouchEvent(false)
                }
                false
            }

            // Add console logger
            setWebChromeClient(
                    object : WebChromeClient() {
                        override fun onCreateWindow(
                            view: WebView?,
                            isDialog: Boolean,
                            isUserGesture: Boolean,
                            resultMsg: android.os.Message?
                        ): Boolean {
                            val newWebView = WebView(view?.context ?: return false)
                            newWebView.webViewClient = object : WebViewClient() {
                                override fun shouldOverrideUrlLoading(
                                    w: WebView?,
                                    request: WebResourceRequest?
                                ): Boolean {
                                    request?.url?.let { uri ->
                                        val url = uri.toString()
                                        
                                        if (url.startsWith("alipays:") || 
                                            url.startsWith("alipay:") || 
                                            url.startsWith("weixin:") ||
                                            url.startsWith("weixins:")) {
                                            try {
                                                val intent = android.content.Intent(android.content.Intent.ACTION_VIEW, uri)
                                                intent.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                                                view?.context?.startActivity(intent)
                                                return true
                                            } catch (e: Exception) {
                                                AppLogger.e("WebViewConfig", "noneinnewopenexternalapp: ${e.message}")
                                            }
                                            return true
                                        }

                                        view?.post {
                                            view.loadUrl(url)
                                        }
                                        return true
                                    }
                                    return false
                                }
                            }
                            val transport = resultMsg?.obj as? WebView.WebViewTransport
                            transport?.webView = newWebView
                            resultMsg?.sendToTarget()
                            return true
                        }

                        override fun onConsoleMessage(consoleMessage: ConsoleMessage): Boolean {
                            AppLogger.d(
                                    "WebViewConsole",
                                    "${consoleMessage.message()} -- From line ${consoleMessage.lineNumber()} of ${consoleMessage.sourceId()}"
                            )
                            return true
                        }

                        override fun onShowCustomView(
                                view: android.view.View,
                                callback: CustomViewCallback
                        ) {
                            super.onShowCustomView(view, callback)
                        }

                        override fun onHideCustomView() {
                            super.onHideCustomView()
                        }

                        override fun onGeolocationPermissionsShowPrompt(
                                origin: String,
                                callback: android.webkit.GeolocationPermissions.Callback
                        ) {
                            callback.invoke(origin, true, false)
                        }

                        override fun onJsAlert(
                                view: WebView?,
                                url: String?,
                                message: String?,
                                result: android.webkit.JsResult?
                        ): Boolean {
                            AppLogger.d("WebViewJS", "Alert: $message")
                            result?.confirm()
                            return true
                        }

                        override fun onJsConfirm(
                                view: WebView?,
                                url: String?,
                                message: String?,
                                result: android.webkit.JsResult?
                        ): Boolean {
                            AppLogger.d("WebViewJS", "Confirm: $message")
                            result?.confirm()
                            return true
                        }

                        override fun onJsPrompt(
                                view: WebView?,
                                url: String?,
                                message: String?,
                                defaultValue: String?,
                                result: android.webkit.JsPromptResult?
                        ): Boolean {
                            AppLogger.d("WebViewJS", "Prompt from $url: $message (default: $defaultValue)")
                            // Do NOT auto-confirm prompts — they may request sensitive input.
                            // Return false to let WebView show the default dialog to the user.
                            return false
                        }
                    }
            )
        }
    }
}
