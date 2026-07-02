package com.twent.core.tools.javascript

import android.content.Context
import com.twent.util.AppLogger
import android.webkit.JavascriptInterface
import android.webkit.WebView
import androidx.annotation.Keep
import androidx.core.content.ContextCompat
import com.twent.core.tools.AIToolHandler
import com.twent.core.tools.BooleanResultData
import com.twent.core.tools.IntResultData
import com.twent.core.tools.StringResultData
import com.twent.data.model.AITool
import com.twent.data.model.ToolParameter
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import org.json.JSONObject
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec
import com.twent.data.preferences.EnvPreferences
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.util.Base64
import com.twent.core.tools.BinaryResultData
import com.twent.core.tools.javascript.JsTimeoutConfig
import com.twent.util.ImagePoolManager
import com.twent.util.OperitPaths
import java.io.ByteArrayOutputStream
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonPrimitive

/**
 *
 *
 * - objectmode: toolCall({ type: "toolType", name: "toolName", params: { param1: "value1" } })
 *
 *
 */
class JsEngine(private val context: Context) {
    companion object {
        private const val TAG = "JsEngine"
        private const val BINARY_DATA_THRESHOLD = 32 * 1024 // 32KB
        private const val BINARY_HANDLE_PREFIX = "@binary_handle:"
    }

    private val bitmapRegistry = ConcurrentHashMap<String, Bitmap>()
    private val binaryDataRegistry = ConcurrentHashMap<String, ByteArray>()

    private var webView: WebView? = null

    // toolhandler
    private val toolHandler = AIToolHandler.getInstance(context)

    private val toolCallInterface = JsToolCallInterface()

    // resultcallback
    private var resultCallback: CompletableFuture<Any?>? = null
    private var intermediateResultCallback: ((Any?) -> Unit)? = null

    private var callbackCounter = 0

    private val toolCallbacks = mutableMapOf<String, CompletableFuture<String>>()

    private var jsEnvironmentInitialized = false

    private var envOverrides: Map<String, String> = emptyMap()

    // initialize WebView
    private fun initWebView() {
        if (webView == null) {
            val latch = CountDownLatch(1)
            ContextCompat.getMainExecutor(context).execute {
                try {
                    webView =
                            WebView(context).apply {
                                settings.javaScriptEnabled = true
                                settings.domStorageEnabled = true //  sessionStorage and localStorage

                                settings.allowFileAccess = false
                                settings.allowContentAccess = false

                                // settingsUser Agent
                                settings.userAgentString = "Operit-JsEngine/1.0"
                                addJavascriptInterface(toolCallInterface, "NativeInterface")
                                loadDataWithBaseURL("https://localhost", "<html></html>", "text/html", "UTF-8", null)
                            }
                    latch.countDown()
                } catch (e: Exception) {
                    AppLogger.e(TAG, "Error initializing WebView: ${e.message}", e)
                    latch.countDown()
                }
            }
            latch.await(10, TimeUnit.SECONDS)
        }
    }

    private fun initJavaScriptEnvironment() {
        if (jsEnvironmentInitialized) {
            return // ifalreadyviainitialize，back
        }

        val operitDownloadDir = OperitPaths.operitRootPathSdcard()
        val operitCleanOnExitDir = OperitPaths.cleanOnExitPathSdcard()

        val initScript =
                """
            window.onerror = function(message, source, lineno, colno, error) {
                try {
                    var errorInfo = {
                        message: message,
                        source: source,
                        line: lineno,
                        column: colno,
                        stack: error && error.stack ? error.stack : "No stack trace available"
                    };
                    
                    console.error("GLOBAL ERROR CAUGHT:", JSON.stringify(errorInfo));
                    
                    if (!window._hasCompleted) {
                        NativeInterface.setError("JavaScript Error: " + message + " at line " + lineno + 
                                               ", column " + colno + " in " + (source || "unknown") + 
                                               "\nStack: " + (error && error.stack ? error.stack : "No stack trace"));
                        window._hasCompleted = true;
                    }
                    
                    return true;
                } catch(e) {
                    console.error("Error in error handler:", e);
                    return false;
                }
            };
            
            // addexceptionobjectextensionmethod，used forformaterrorinformation
            window.formatErrorDetails = function(error) {
                if (!error) return "Unknown error";
                
                try {
                    var details = {
                        name: error.name || "Error",
                        message: error.message || String(error),
                        stack: error.stack || "No stack trace available",
                        fileName: error.fileName || "Unknown file",
                        lineNumber: error.lineNumber || "Unknown line",
                        columnNumber: error.columnNumber || "Unknown column"
                    };
                    
                    if (details.stack && (!details.fileName || details.fileName === "Unknown file")) {
                        var stackMatch = details.stack.match(/at\s+.*?\s+\((.+):(\d+):(\d+)\)/);
                        if (stackMatch) {
                            details.fileName = stackMatch[1] || details.fileName;
                            details.lineNumber = stackMatch[2] || details.lineNumber;
                            details.columnNumber = stackMatch[3] || details.columnNumber;
                        }
                    }
                    
                    var formattedMessage = details.name + ": " + details.message + "\n" +
                                          "File: " + details.fileName + "\n" +
                                          "Line: " + details.lineNumber + ", Column: " + details.columnNumber + "\n" +
                                          "Stack Trace:\n" + details.stack;
                    
                    return {
                        formatted: formattedMessage,
                        details: details
                    };
                } catch (e) {
                    console.error("Error formatting error details:", e);
                    return {
                        formatted: String(error),
                        details: { message: String(error) }
                    };
                }
            };
            
            window.reportDetailedError = function(error, context) {
                var errorDetails = window.formatErrorDetails(error);
                console.error("DETAILED ERROR (" + (context || "unknown context") + "):", errorDetails.formatted);
                
                if (typeof NativeInterface !== 'undefined' && NativeInterface.reportError) {
                    try {
                        NativeInterface.reportError(
                            errorDetails.details.name || "Error",
                            errorDetails.details.message || String(error),
                            errorDetails.details.lineNumber || 0,
                            errorDetails.details.stack || "No stack trace"
                        );
                    } catch (e) {
                        console.error("Failed to report error to native interface:", e);
                    }
                }
                
                return errorDetails;
            };
            
            (function() {
                var originalConsole = {
                    log: console.log,
                    error: console.error,
                    warn: console.warn,
                    info: console.info
                };
                
                console.log = function() {
                    try {
                        var args = Array.prototype.slice.call(arguments);
                        var message = args.map(function(arg) {
                            return typeof arg === 'object' ? JSON.stringify(arg) : String(arg);
                        }).join(' ');
                        
                        originalConsole.log.apply(console, arguments);
                        
                        if (typeof NativeInterface !== 'undefined' && NativeInterface.logInfo) {
                            NativeInterface.logInfo("LOG: " + message);
                        }
                    } catch(e) {
                        originalConsole.error("Error in console.log:", e);
                    }
                };
                
                console.error = function() {
                    try {
                        var args = Array.prototype.slice.call(arguments);
                        var message = args.map(function(arg) {
                            return typeof arg === 'object' ? JSON.stringify(arg) : String(arg);
                        }).join(' ');
                        
                        originalConsole.error.apply(console, arguments);
                        
                        if (typeof NativeInterface !== 'undefined' && NativeInterface.logError) {
                            NativeInterface.logError("ERROR: " + message);
                        }
                    } catch(e) {
                        originalConsole.error("Error in console.error:", e);
                    }
                };
            })();
            
            function toolCall(toolType, toolName, toolParams) {
                // Create a Promise wrapping the tool call
                return new Promise((resolve, reject) => {
                    try {
                        const callbackId = '_tc_' + Date.now() + '_' + Math.random().toString(36).substr(2, 9);
                        
                        let type, name, params;
                        
                        if (arguments.length === 1 && typeof toolType === 'object') {
                            // objectmode: toolCall({type: "...", name: "...", params: {...}})
                            const config = toolType;
                            type = config.type || "default";
                            name = config.name || "";
                            
                            try {
                                let paramsObj = {};
                                if (config.params && typeof config.params === 'object') {
                                    paramsObj = Object.assign({}, config.params);
                                }
                                params = JSON.stringify(paramsObj);
                            } catch (e) {
                                console.error("Error serializing object mode params:", e);
                                params = "{}";
                            }
                        } else if (arguments.length === 1 && typeof toolType === 'string') {
                            // stringmode: toolCall("toolName")
                            type = "default";
                            name = toolType;
                            params = "{}";
                        } else if (arguments.length === 2 && typeof toolName === 'object') {
                            type = "default";
                            name = toolType;
                            
                            try {
                                const paramsCopy = Object.assign({}, toolName || {});
                                params = JSON.stringify(paramsCopy);
                            } catch (e) {
                                console.error("Error serializing params:", e);
                                params = "{}";
                            }
                        } else {
                            type = toolType || "default";
                            name = toolName || "";
                            
                            try {
                                const paramsCopy = Object.assign({}, toolParams || {});
                                params = JSON.stringify(paramsCopy);
                            } catch (e) {
                                console.error("Error serializing params:", e);
                                params = "{}";
                            }
                        }
                        
                        NativeInterface.callToolAsync(callbackId, type, name, params);
                        
                        // registercallbackprocess
                        window[callbackId] = function(result, isError) {
                            // cleanupcallback
                            delete window[callbackId];
                            
                            // Handle the structured result
                            if (isError) {
                                // Error results are now structured JSON objects
                                if (typeof result === 'object' && result.success === false) {
                                    reject(new Error(result.error || "Unknown error"));
                                } else {
                                    reject(new Error(typeof result === 'string' ? result : JSON.stringify(result)));
                                }
                            } else {
                                try {
                                    // Process structured result
                                    let processedResult;
                                    
                                    // If it's already a JS object (from JSON in sendToolResult)
                                    if (typeof result === 'object') {
                                        if (result.success) {
                                            // Return just the data part of successful results
                                            processedResult = result.data;
                                        } else {
                                            // For error objects, reject the promise
                                            reject(new Error(result.error || "Unknown error"));
                                            return;
                                        }
                                    } 
                                    // If it's a JSON string
                                    else if (typeof result === 'string' && (result.startsWith('{') || result.startsWith('['))) {
                                        const parsedResult = JSON.parse(result);
                                        
                                        // Check if it's our ToolResult format
                                        if (parsedResult && typeof parsedResult === 'object' && 'success' in parsedResult) {
                                            if (parsedResult.success) {
                                                // Return just the data for successful results
                                                processedResult = parsedResult.data;
                                            } else {
                                                // For error results, reject the promise
                                                reject(new Error(parsedResult.error || "Unknown error"));
                                                return;
                                            }
                                        } else {
                                            // Regular JSON result (legacy or other format)
                                            processedResult = parsedResult;
                                        }
                                    } else {
                                        // Plain string or other primitive
                                        processedResult = result;
                                    }
                                    
                                    // Resolve the promise with the final processed result
                                    resolve(processedResult);
                                } catch (e) {
                                    // If any parsing error occurs, return the original result
                                    console.error("Error processing tool result:", e);
                                    resolve(result);
                                }
                            }
                        };
                    } catch (error) {
                        reject(error);
                    }
                });
            }

            function getEnv(key) {
                try {
                    if (typeof NativeInterface !== 'undefined' && NativeInterface.getEnv) {
                        var name = String(key || "").trim();
                        if (!name) {
                            return undefined;
                        }
                        var value = NativeInterface.getEnv(name);
                        if (value === null || value === undefined || value === "") {
                            return undefined;
                        }
                        return String(value);
                    }
                } catch (e) {
                    console.error("getEnv error:", e);
                }
                return undefined;
            }

            function getState() {
                try {
                    var v = window['__operit_package_state'];
                    if (v === null || v === undefined || v === "") {
                        return undefined;
                    }
                    return String(v);
                } catch (e) {
                    return undefined;
                }
            }

            function getLang() {
                try {
                    var v = window['__operit_package_lang'];
                    if (v === null || v === undefined || v === "") {
                        return "en";
                    }
                    return String(v);
                } catch (e) {
                    return "en";
                }
            }

            function getCallerName() {
                try {
                    var v = window['__operit_package_caller_name'];
                    if (v === null || v === undefined || v === "") {
                        return undefined;
                    }
                    return String(v);
                } catch (e) {
                    return undefined;
                }
            }

            function getChatId() {
                try {
                    var v = window['__operit_package_chat_id'];
                    if (v === null || v === undefined || v === "") {
                        return undefined;
                    }
                    return String(v);
                } catch (e) {
                    return undefined;
                }
            }

            function getCallerCardId() {
                try {
                    var v = window['__operit_package_caller_card_id'];
                    if (v === null || v === undefined || v === "") {
                        return undefined;
                    }
                    return String(v);
                } catch (e) {
                    return undefined;
                }
            }

            // Operit standard directories (injected from native)
            var OPERIT_DOWNLOAD_DIR = ${JSONObject.quote(operitDownloadDir)};
            var OPERIT_CLEAN_ON_EXIT_DIR = ${JSONObject.quote(operitCleanOnExitDir)};
            
            ${getJsToolsDefinition()}
            
            function complete(result) {
                try {
                    console.log("complete() called with result type: " + typeof result);
                    
                    if (!window._hasCompleted) {
                        window._hasCompleted = true;
                        clearTimeout(window._safetyTimeout);
                        
                        let serializedResult;
                        try {
                            serializedResult = JSON.stringify(result);
                            console.log("Result serialized successfully, length: " + serializedResult.length);
                        } catch (serializeError) {
                            console.error("Failed to serialize result:", serializeError);
                            serializedResult = JSON.stringify({
                                error: "Failed to serialize result",
                                message: String(serializeError),
                                result: String(result).substring(0, 1000)
                            });
                        }
                        
                        // viaJavaScriptinterfacesendresult
                        try {
                            console.log("Calling NativeInterface.setResult...");
                            NativeInterface.setResult(serializedResult);
                            console.log("NativeInterface.setResult call completed");
                        } catch (nativeError) {
                            console.error("Error calling NativeInterface:", nativeError);
                            setTimeout(() => {
                                try {
                                    console.log("Retrying NativeInterface.setResult...");
                                    NativeInterface.setResult(serializedResult);
                                } catch (retryError) {
                                    console.error("Retry also failed:", retryError);
                                }
                            }, 100);
                        }
                    } else {
                        console.warn("complete() called but execution was already completed");
                    }
                } catch (completeError) {
                    console.error("Error in complete function:", completeError);
                    try {
                        NativeInterface.setError("Error in complete function: " + completeError.message);
                    } catch (e) {
                        console.error("Failed to report complete error:", e);
                    }
                }
            }

            function sendIntermediateResult(result) {
                try {
                    if (window._hasCompleted) {
                        console.warn("sendIntermediateResult called after execution was completed. Ignoring.");
                        return;
                    }
                    
                    let serializedResult;
                    try {
                        serializedResult = JSON.stringify(result);
                    } catch (serializeError) {
                        console.error("Failed to serialize intermediate result:", serializeError);
                        serializedResult = JSON.stringify({
                            error: "Failed to serialize result",
                            message: String(serializeError)
                        });
                    }
                    NativeInterface.sendIntermediateResult(serializedResult);
                } catch (error) {
                    console.error("Error in sendIntermediateResult function:", error);
                }
            }
            
            ${getJsThirdPartyLibraries()}

            ${loadCryptoJs(context)}
            
            ${loadJimpJs(context)}
            
            ${loadUINodeJs(context)}
            
            ${loadAndroidUtilsJs(context)}
            
            ${loadOkHttp3Js(context)}
            
            ${loadPakoJs(context)}
            
            function __handleAsync(possiblePromise) {
                if (possiblePromise instanceof Promise) {
                    console.log("Detected async Promise, waiting for resolution...");
                    
                    const asyncTimeout = setTimeout(() => {
                        if (!window._hasCompleted) {
                            console.log("Async Promise timeout reached after ${JsTimeoutConfig.ASYNC_PROMISE_TIMEOUT_SECONDS} seconds");
                            try {
                                window._hasCompleted = true;
                                // createtimeoutresult
                                const timeoutResult = {
                                    warning: "Operation timeout", 
                                    result: "Promise did not resolve within the time limit (${JsTimeoutConfig.ASYNC_PROMISE_TIMEOUT_SECONDS} seconds)"
                                };
                                
                                NativeInterface.setResult(JSON.stringify(timeoutResult));
                                console.log("Timeout result set from Promise handler");
                            } catch (e) {
                                console.error("Error during timeout handling:", e);
                            }
                        }
                    }, ${JsTimeoutConfig.ASYNC_PROMISE_TIMEOUT_SECONDS * 1000}); // timeoutshort
                    
                    possiblePromise
                        .then(result => {
                            clearTimeout(asyncTimeout);
                            console.log("Async Promise resolved successfully");
                            if (!window._hasCompleted) {
                                try {
                                    window._hasCompleted = true;
                                    let serializedResult;
                                    try {
                                        serializedResult = JSON.stringify(result);
                                    } catch (serializeError) {
                                        console.error("Failed to serialize Promise result:", serializeError);
                                        serializedResult = JSON.stringify({
                                            error: "Failed to serialize result",
                                            message: String(serializeError),
                                            result: String(result).substring(0, 1000)
                                        });
                                    }
                                    NativeInterface.setResult(serializedResult);
                                    console.log("Result set from Promise resolution");
                                } catch (completionError) {
                                    console.error("Error during async completion:", completionError);
                                    NativeInterface.setError("Async completion error: " + completionError.message);
                                }
                            } else {
                                console.log("Promise resolved, but execution was already completed");
                            }
                        })
                        .catch(error => {
                            clearTimeout(asyncTimeout);
                            
                            const errorReport = window.reportDetailedError(error, "Async Promise Rejection");
                            
                            if (!window._hasCompleted) {
                                try {
                                    window._hasCompleted = true;
                                    
                                    NativeInterface.setError(JSON.stringify({
                                        error: "Promise rejection",
                                        details: errorReport.details,
                                        formatted: errorReport.formatted
                                    }));
                                    
                                    console.log("Detailed error information reported from Promise rejection");
                                } catch (errorHandlingError) {
                                    console.error("Error during async error handling:", errorHandlingError);
                                    
                                    try {
                                        NativeInterface.setError("Error in Promise: " + String(error) + 
                                                               "\nError handling failed: " + String(errorHandlingError));
                                    } catch (e) {
                                        console.error("Complete failure in error handling chain:", e);
                                    }
                                }
                            }
                        });
                    return true; // Signal that we're handling it asynchronously
                }
                return false; // Not a promise
            }
        """.trimIndent()

        val initLatch = CountDownLatch(1)
        ContextCompat.getMainExecutor(context).execute {
            try {
                webView?.evaluateJavascript(initScript) { result ->
                    AppLogger.d(TAG, "JS environment initialization completed: $result")
                    try {
                        webView?.evaluateJavascript("typeof __handleAsync === 'function'") { checkResult ->
                            val isHandleAsyncDefined = checkResult == "true"
                            if (isHandleAsyncDefined) {
                                jsEnvironmentInitialized = true
                            } else {
                                jsEnvironmentInitialized = false
                                AppLogger.e(TAG, "__handleAsync is not defined after JS environment initialization. Result: $checkResult")
                            }
                            initLatch.countDown()
                        }
                    } catch (e: Exception) {
                        AppLogger.e(TAG, "Failed to verify __handleAsync after JS environment initialization: ${e.message}", e)
                        jsEnvironmentInitialized = false
                        initLatch.countDown()
                    }
                }
            } catch (e: Exception) {
                AppLogger.e(TAG, "Failed to initialize JS environment: ${e.message}", e)
                jsEnvironmentInitialized = false
                initLatch.countDown()
            }
        }

        try {
            if (!initLatch.await(10, TimeUnit.SECONDS)) {
                AppLogger.w(TAG, "JS environment initialization timeout after 10 seconds")
            }
        } catch (e: InterruptedException) {
            AppLogger.e(TAG, "JS environment initialization interrupted", e)
            Thread.currentThread().interrupt()
        }
    }

    /**
     */
    fun executeScriptFunction(
            script: String,
            functionName: String,
            params: Map<String, Any?>,
            envOverrides: Map<String, String> = emptyMap(),
            onIntermediateResult: ((Any?) -> Unit)? = null
    ): Any? {
        // Reset any previous state
        resetState()
        this.envOverrides = envOverrides
        this.intermediateResultCallback = onIntermediateResult

        initWebView()

        if (!jsEnvironmentInitialized) {
            initJavaScriptEnvironment()
        }

        val future = CompletableFuture<Any?>()
        resultCallback = future

        val paramsJson = JSONObject(params).toString()

        val executionScript =
                """
            (function() {
                try {
                    var highestTimeoutId = setTimeout(";");
                    for (var i = 0 ; i < highestTimeoutId ; i++) {
                        clearTimeout(i);
                        clearInterval(i);
                    }
                } catch(e) {}
            })();
            
            var params = $paramsJson;
            window._hasCompleted = false;
            try {
                var __operitState = (params && params.__operit_package_state !== undefined && params.__operit_package_state !== null && String(params.__operit_package_state).length > 0)
                    ? String(params.__operit_package_state)
                    : undefined;
                window['__operit_package_state'] = __operitState;
            } catch (e) {
            }
            try {
                var __operitLang = (params && params.__operit_package_lang !== undefined && params.__operit_package_lang !== null && String(params.__operit_package_lang).length > 0)
                    ? String(params.__operit_package_lang)
                    : undefined;
                window['__operit_package_lang'] = __operitLang;
            } catch (e) {
            }
            try {
                var __operitCallerName = (params && params.__operit_package_caller_name !== undefined && params.__operit_package_caller_name !== null && String(params.__operit_package_caller_name).length > 0)
                    ? String(params.__operit_package_caller_name)
                    : undefined;
                window['__operit_package_caller_name'] = __operitCallerName;
            } catch (e) {
            }
            try {
                var __operitChatId = (params && params.__operit_package_chat_id !== undefined && params.__operit_package_chat_id !== null && String(params.__operit_package_chat_id).length > 0)
                    ? String(params.__operit_package_chat_id)
                    : undefined;
                window['__operit_package_chat_id'] = __operitChatId;
            } catch (e) {
            }
            try {
                var __operitCallerCardId = (params && params.__operit_package_caller_card_id !== undefined && params.__operit_package_caller_card_id !== null && String(params.__operit_package_caller_card_id).length > 0)
                    ? String(params.__operit_package_caller_card_id)
                    : undefined;
                window['__operit_package_caller_card_id'] = __operitCallerCardId;
            } catch (e) {
            }
            
            window._safetyTimeout = setTimeout(function() {
                if (!window._hasCompleted) {
                    console.log("Safety timeout warning at " + (${JsTimeoutConfig.PRE_TIMEOUT_SECONDS}) + " seconds");
                    setTimeout(function() {
                        if (!window._hasCompleted) {
                            window._hasCompleted = true;
                            NativeInterface.setResult("Script execution timed out after ${JsTimeoutConfig.MAIN_TIMEOUT_SECONDS} seconds");
                        }
                    }, 5000); // againetc.5
                }
            }, ${JsTimeoutConfig.PRE_TIMEOUT_SECONDS * 1000});
            
            try {
                let moduleResult = (function() {
                    const module = {exports: {}};
                    const exports = module.exports;
                    
                    const require = function(moduleName) {
                        console.log('Attempted to require: ' + moduleName);
                        if (moduleName === 'lodash') return _;
                        if (moduleName === 'uuid') {
                            return {
                                v4: function() {
                                    return 'xxxxxxxx-xxxx-4xxx-yxxx-xxxxxxxxxxxx'.replace(/[xy]/g, function(c) {
                                        var r = Math.random() * 16 | 0, v = c == 'x' ? r : (r & 0x3 | 0x8);
                                        return v.toString(16);
                                    });
                                }
                            };
                        }
                        if (moduleName === 'axios') {
                            return {
                                get: (url, config) => {
                                    const params = config ? Object.assign({}, { url }, config) : { url };
                                    return toolCall("http_request", params);
                                },
                                post: (url, data, config) => {
                                    const params = config ? Object.assign({}, { url, data }, config) : { url, data };
                                    return toolCall("http_request", params);
                                }
                            };
                        }
                        return {};
                    };
                    
                    ${script}
                    
                    // backmoduleenvironment
                    return {
                        module: module,
                        exports: exports,
                        foundFunction: null
                    };
                })();
                
                // frommoduleenvironmentmediumgetresult
                const module = moduleResult.module;
                const moduleResultExports = moduleResult.exports;
                
                let functionResult = null;
                let functionFound = false;
                
                if (typeof moduleResultExports['${functionName}'] === 'function') {
                    functionFound = true;
                    functionResult = moduleResultExports['${functionName}'](params);
                } else if (typeof module.exports['${functionName}'] === 'function') {
                    functionFound = true;
                    functionResult = module.exports['${functionName}'](params);
                } else if (typeof window['${functionName}'] === 'function') {
                    // globalfunction
                    functionFound = true;
                    functionResult = window['${functionName}'](params);
                }
                
                if (functionFound) {
                    var handledAsync = false;
                    try {
                        if (typeof __handleAsync === 'function') {
                            handledAsync = __handleAsync(functionResult);
                        }
                    } catch (e) {
                        console.error("Error calling __handleAsync:", e);
                    }
                    if (!handledAsync) {
                        if (!window._hasCompleted) {
                            NativeInterface.setResult(JSON.stringify(functionResult));
                        }
                    }
                } else {
                    var availableFunctions = [];
                    for (var key in moduleResultExports) {
                        if (typeof moduleResultExports[key] === 'function') {
                            availableFunctions.push(key);
                        }
                    }
                    for (var key in module.exports) {
                        if (typeof module.exports[key] === 'function' && !availableFunctions.includes(key)) {
                            availableFunctions.push(key);
                        }
                    }
                    
                    var errorMsg = "Function '${functionName}' not found in script. Available functions: " + 
                                  (availableFunctions.length > 0 ? availableFunctions.join(", ") : "none");
                    NativeInterface.setError(errorMsg);
                }
            } catch (error) {
                NativeInterface.setError("Script error: " + error.message);
            }
        """.trimIndent()

        ContextCompat.getMainExecutor(context).execute {
            webView?.evaluateJavascript(executionScript) { result ->
                AppLogger.d(TAG, "Script execution dispatched. Sync result: $result (final async result is handled separately)")
            }
        }

        // waitresultortimeout
        return try {
            val preTimeoutTimer = java.util.Timer()

            preTimeoutTimer.schedule(
                    object : java.util.TimerTask() {
                        override fun run() {
                            try {
                                if (!future.isDone) {
                                    AppLogger.d(TAG, "Pre-timeout warning triggered")
                                    ContextCompat.getMainExecutor(context).execute {
                                        webView?.evaluateJavascript(
                                                """
                                    if (typeof complete === 'function' && !window._hasCompleted) {
                                        console.log("Script execution approaching timeout");
                                    }
                                """,
                                                null
                                        )
                                    }
                                }
                            } catch (e: Exception) {
                                AppLogger.e(TAG, "Error in pre-timeout handler: ${e.message}", e)
                            }
                        }
                    },
                    JsTimeoutConfig.PRE_TIMEOUT_SECONDS * 1000
            )

            try {
                val result = future.get(JsTimeoutConfig.MAIN_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                preTimeoutTimer.cancel()
                result
            } catch (e: Exception) {
                preTimeoutTimer.cancel()
                throw e
            }
        } catch (e: Exception) {
            AppLogger.e(TAG, "Script execution timed out or failed: ${e.message}", e)
            ContextCompat.getMainExecutor(context).execute {
                webView?.evaluateJavascript(
                        "window._hasCompleted = true; clearTimeout(window._safetyTimeout);",
                        null
                )
            }
            "Error: ${e.message}"
        }
    }

    private fun resetState() {
        if (resultCallback != null && !resultCallback!!.isDone) {
            try {
                resultCallback?.complete("Execution canceled: new execution started")
            } catch (e: Exception) {
                AppLogger.e(TAG, "Error completing previous callback: ${e.message}", e)
            }
        }
        resultCallback = null
        intermediateResultCallback = null

        toolCallbacks.forEach { (_, future) ->
            if (!future.isDone) {
                future.complete("Operation canceled: engine reset")
            }
        }
        toolCallbacks.clear()

        envOverrides = emptyMap()

        bitmapRegistry.values.forEach { it.recycle() }
        bitmapRegistry.clear()

        binaryDataRegistry.clear()

        if (webView != null) {
            ContextCompat.getMainExecutor(context).execute {
                try {
                    webView?.evaluateJavascript(
                            """
                        (function() {
                            var highestTimeoutId = setTimeout(";");
                            for (var i = 0 ; i < highestTimeoutId ; i++) {
                                clearTimeout(i);
                                clearInterval(i);
                            }
                        })();
                    """,
                            null
                    )
                } catch (e: Exception) {
                    AppLogger.e(TAG, "Error in WebView cleanup: ${e.message}", e)
                }
            }
        }
    }

    @Keep
    inner class JsToolCallInterface {

        @JavascriptInterface
        fun decompress(data: String, algorithm: String): String {
            return try {
                if (algorithm.lowercase() != "deflate") {
                    throw IllegalArgumentException("Unsupported algorithm: $algorithm. Only 'deflate' is supported.")
                }

                val compressedData: ByteArray = if (data.startsWith(BINARY_HANDLE_PREFIX)) {
                    val handle = data.substring(BINARY_HANDLE_PREFIX.length)
                    binaryDataRegistry.remove(handle)
                        ?: throw Exception("Invalid or expired binary handle: $handle")
                } else {
                    // Assume Base64 encoding if no handle is present
                    Base64.decode(data, Base64.NO_WRAP)
                }

                if (compressedData.isEmpty()) {
                    return ""
                }

                val inflater = java.util.zip.Inflater(true) // using nowrap=true process zliboriginal DEFLATE data
                inflater.setInput(compressedData)
                val outputStream = ByteArrayOutputStream()
                val buffer = ByteArray(1024)

                while (!inflater.finished()) {
                    val count = inflater.inflate(buffer)
                    if (count == 0 && inflater.needsInput()) {
                        // This indicates an incomplete or corrupt stream.
                        throw java.util.zip.DataFormatException("Input is incomplete or corrupt")
                    }
                    outputStream.write(buffer, 0, count)
                }

                outputStream.close()
                inflater.end()
                
                outputStream.toByteArray().toString(Charsets.UTF_8)

            } catch (e: Exception) {
                AppLogger.e(TAG, "Native decompress operation failed: ${e.message}", e)
                "{\"nativeError\":\"${e.message?.replace("\"", "'")}\"}"
            }
        }

        @JavascriptInterface
        fun getEnv(key: String): String? {
            return try {
                val name = key.trim()
                if (name.isEmpty()) {
                    ""
                } else {
                    val overridden = envOverrides[name]
                    if (!overridden.isNullOrEmpty()) {
                        overridden
                    } else {
                        EnvPreferences.getInstance(context).getEnv(name) ?: ""
                    }
                }
            } catch (e: Exception) {
                AppLogger.e(TAG, "Error reading environment variable from JS: $key", e)
                ""
            }
        }

        @JavascriptInterface
        fun registerImageFromBase64(base64: String, mimeType: String): String {
            return try {
                val finalMime = if (mimeType.isNotBlank()) mimeType else "image/png"
                val id = ImagePoolManager.addImageFromBase64(base64, finalMime)
                if (id != "error") {
                    "<link type=\"image\" id=\"$id\"></link>"
                } else {
                    "[image registration failed]"
                }
            } catch (e: Exception) {
                AppLogger.e(TAG, "registerImageFromBase64 failed: ${e.message}", e)
                "[image registration failed: ${e.message}]"
            }
        }

        @JavascriptInterface
        fun registerImageFromPath(path: String): String {
            return try {
                val id = ImagePoolManager.addImage(path)
                if (id != "error") {
                    "<link type=\"image\" id=\"$id\"></link>"
                } else {
                    "[image registration failed]"
                }
            } catch (e: Exception) {
                AppLogger.e(TAG, "registerImageFromPath failed: ${e.message}", e)
                "[image registration failed: ${e.message}]"
            }
        }

        @JavascriptInterface
        fun image_processing(callbackId: String, operation: String, argsJson: String) {
            Thread {
                try {
                    val args = Json.decodeFromString(ListSerializer(JsonElement.serializer()), argsJson)
                    val result: Any? = when (operation.lowercase()) {
                        "read" -> {
                            AppLogger.d(TAG, "Entering 'read' operation in image_processing.")
                            val data = args[0].jsonPrimitive.content
                            val decodedBytes: ByteArray
                            if (data.startsWith(BINARY_HANDLE_PREFIX)) {
                                val handle = data.substring(BINARY_HANDLE_PREFIX.length)
                                AppLogger.d(TAG, "Reading image from binary handle: $handle")
                                decodedBytes = binaryDataRegistry.remove(handle)
                                    ?: throw Exception("Invalid or expired binary handle: $handle")
                            } else {
                                AppLogger.d(TAG, "Reading image from Base64 string.")
                                decodedBytes = Base64.decode(data, Base64.DEFAULT)
                            }
                            AppLogger.d(TAG, "Decoded data to ${decodedBytes.size} bytes.")

                            val bitmap = BitmapFactory.decodeByteArray(decodedBytes, 0, decodedBytes.size)

                            if (bitmap == null) {
                                AppLogger.e(TAG, "BitmapFactory.decodeByteArray returned null. Throwing exception.")
                                throw Exception("Failed to decode image. The format may be unsupported or data is corrupt.")
                            } else {
                                AppLogger.d(TAG, "BitmapFactory.decodeByteArray returned a non-null Bitmap.")
                                AppLogger.d(TAG, "Bitmap dimensions: ${bitmap.width}x${bitmap.height}")
                                AppLogger.d(TAG, "Bitmap config: ${bitmap.config}")
                                val id = UUID.randomUUID().toString()
                                AppLogger.d(TAG, "Storing bitmap with ID: $id")
                                bitmapRegistry[id] = bitmap
                                id
                            }
                        }
                        "create" -> {
                            val width = args[0].jsonPrimitive.int
                            val height = args[1].jsonPrimitive.int
                            val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                            val id = UUID.randomUUID().toString()
                            bitmapRegistry[id] = bitmap
                            id
                        }
                        "crop" -> {
                            val id = args[0].jsonPrimitive.content
                            AppLogger.d(TAG, "Attempting to crop bitmap with ID: $id")
                            val x = args[1].jsonPrimitive.int
                            val y = args[2].jsonPrimitive.int
                            val w = args[3].jsonPrimitive.int
                            val h = args[4].jsonPrimitive.int
                            val originalBitmap = bitmapRegistry[id]
                                ?: throw Exception("Source bitmap not found for crop (ID: $id)")
                            val croppedBitmap = Bitmap.createBitmap(originalBitmap, x, y, w, h)
                            val newId = UUID.randomUUID().toString()
                            bitmapRegistry[newId] = croppedBitmap
                            newId
                        }
                        "composite" -> {
                            val baseId = args[0].jsonPrimitive.content
                            val srcId = args[1].jsonPrimitive.content
                            AppLogger.d(TAG, "Attempting to composite with base ID: $baseId and src ID: $srcId")
                            val x = args[2].jsonPrimitive.int
                            val y = args[3].jsonPrimitive.int
                            val baseBitmap = bitmapRegistry[baseId]
                                ?: throw Exception("Base bitmap not found for composite (ID: $baseId)")
                            val srcBitmap = bitmapRegistry[srcId]
                                ?: throw Exception("Source bitmap not found for composite (ID: $srcId)")
                            val canvas = Canvas(baseBitmap)
                            canvas.drawBitmap(srcBitmap, x.toFloat(), y.toFloat(), null)
                            null
                        }
                        "getwidth" -> {
                            val id = args[0].jsonPrimitive.content
                            AppLogger.d(TAG, "Attempting to getWidth for bitmap with ID: $id")
                            bitmapRegistry[id]?.width ?: throw Exception("Bitmap not found for getWidth (ID: $id)")
                        }
                        "getheight" -> {
                            val id = args[0].jsonPrimitive.content
                            AppLogger.d(TAG, "Attempting to getHeight for bitmap with ID: $id")
                            bitmapRegistry[id]?.height ?: throw Exception("Bitmap not found for getHeight (ID: $id)")
                        }
                        "getbase64" -> {
                            val id = args[0].jsonPrimitive.content
                            AppLogger.d(TAG, "Attempting to getBase64 for bitmap with ID: $id")
                            val mime = args.getOrNull(1)?.jsonPrimitive?.content ?: "image/jpeg"
                            val bitmap = bitmapRegistry[id]
                                ?: throw Exception("Bitmap not found for getBase64 (ID: $id)")
                            val outputStream = ByteArrayOutputStream()
                            val format = if (mime == "image/png") Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG
                            bitmap.compress(format, 90, outputStream)
                            Base64.encodeToString(outputStream.toByteArray(), Base64.NO_WRAP)
                        }
                        "release" -> {
                            val id = args[0].jsonPrimitive.content
                            AppLogger.d(TAG, "Attempting to release bitmap with ID: $id")
                            bitmapRegistry.remove(id)?.recycle()
                            null
                        }
                        else -> throw IllegalArgumentException("Unknown image operation: $operation")
                    }
                    val jsonResultElement = when (result) {
                        is String -> JsonPrimitive(result)
                        is Number -> JsonPrimitive(result)
                        is Boolean -> JsonPrimitive(result)
                        null -> JsonNull
                        else -> JsonPrimitive(result.toString()) // Fallback
                    }
                    sendToolResult(callbackId, Json.encodeToString(JsonElement.serializer(), jsonResultElement), false)
                } catch (e: Exception) {
                    AppLogger.e(TAG, "Native image processing failed: ${e.message}", e)
                    sendToolResult(callbackId, e.message ?: "Unknown image processing error", true)
                }
            }.start()
        }

        @JavascriptInterface
        fun crypto(algorithm: String, operation: String, argsJson: String): String {
            return try {
                // Deserialize the JSON array of arguments
                val args = Json.decodeFromString(ListSerializer(String.serializer()), argsJson)

                when (algorithm.lowercase()) {
                    "md5" -> {
                        // MD5 expects a single string argument
                        val input = args.getOrNull(0) ?: ""
                        val md = MessageDigest.getInstance("MD5")
                        // Explicitly use UTF-8 to ensure consistency with JS
                        val digest = md.digest(input.toByteArray(Charsets.UTF_8))
                        // Convert byte array to hex string
                        digest.joinToString("") { "%02x".format(it) }
                    }
                    "aes" -> {
                        when (operation.lowercase()) {
                            "decrypt" -> {
                                val data = args.getOrNull(0) ?: ""
                                val keyHex = args.getOrNull(1) ?: throw IllegalArgumentException("Missing key for AES decryption")

                                // CRITICAL FIX: The key is not the 16-byte hex-decoded value of the MD5,
                                // but the 32-byte UTF-8 representation of the MD5 hex string itself.
                                val keyBytes = keyHex.toByteArray(Charsets.UTF_8)
                                
                                // Use the provided key for decryption
                                val secretKey = SecretKeySpec(keyBytes, "AES")
                                // Switch to NoPadding and handle it manually, as per the reference code.
                                val cipher = Cipher.getInstance("AES/ECB/NoPadding")
                                cipher.init(Cipher.DECRYPT_MODE, secretKey)
                                val decodedData = android.util.Base64.decode(data, android.util.Base64.DEFAULT)
                                val decryptedWithPadding = cipher.doFinal(decodedData)

                                // Manual PKCS7 unpadding
                                if (decryptedWithPadding.isEmpty()) {
                                    return "" // Or throw an exception
                                }

                                val paddingLength = decryptedWithPadding.last().toInt()

                                if (paddingLength < 1 || paddingLength > decryptedWithPadding.size) {
                                     // This can happen if the key is wrong and the decrypted data is garbage.
                                     throw Exception("Invalid PKCS7 padding length: $paddingLength")
                                }
                                
                                val decryptedBytes = decryptedWithPadding.copyOfRange(0, decryptedWithPadding.size - paddingLength)
                                
                                String(decryptedBytes, Charsets.UTF_8)
                            }
                            else -> throw IllegalArgumentException("Unknown AES operation: $operation")
                        }
                    }
                    else -> throw IllegalArgumentException("Unknown algorithm: $algorithm")
                }
            } catch (e: Exception) {
                AppLogger.e(TAG, "Native crypto operation failed: ${e.message}", e)
                // Return a structured error JSON that the JS bridge can understand
                "{\"nativeError\":\"${e.message?.replace("\"", "'")}\"}"
            }
        }

        @JavascriptInterface
        fun sendIntermediateResult(result: String) {
            try {
                AppLogger.d(TAG, "Received intermediate result from JS: ${result.take(200)}")
                ContextCompat.getMainExecutor(context).execute {
                    intermediateResultCallback?.invoke(result)
                }
            } catch (e: Exception) {
                AppLogger.e(TAG, "Error processing intermediate result: ${e.message}", e)
            }
        }

        @JavascriptInterface
        fun callTool(toolType: String, toolName: String, paramsJson: String): String {
            try {
                // parseparameters
                val params = mutableMapOf<String, String>()
                val jsonObject = JSONObject(paramsJson)
                jsonObject.keys().forEach { key ->
                    params[key] = jsonObject.opt(key)?.toString() ?: ""
                }

                AppLogger.d(TAG, "[Sync] JavaScript tool call: $toolType:$toolName with params: $params")

                // parametersverify
                if (toolName.isEmpty()) {
                    AppLogger.e(TAG, "Tool name cannot be empty")
                    return "Error: Tool name cannot be empty"
                }

                // buildtoolparameters
                val toolParameters =
                        params.map { (name, value) -> ToolParameter(name = name, value = value) }

                val fullToolName =
                        if (toolType.isNotEmpty() && toolType != "default") {
                            "$toolType:$toolName"
                        } else {
                            toolName
                        }

                val aiTool = AITool(name = fullToolName, parameters = toolParameters)

                AppLogger.d(TAG, "Executing tool (sync): $fullToolName")

                val result = toolHandler.executeTool(aiTool)

                if (result.success) {
                    val resultString = result.result.toString()
                    AppLogger.d(
                            TAG,
                            "[Sync] Tool execution succeeded: ${resultString.take(1000)}${if (resultString.length > 1000) "..." else ""}"
                    )
                } else {
                    AppLogger.e(TAG, "[Sync] Tool execution failed: ${result.error}")
                }

                // backresult
                return if (result.success) {
                    // Convert tool result to JSON for proper handling of structured data
                    val resultJson =
                            Json.encodeToString(
                                    JsonElement.serializer(),
                                    buildJsonObject {
                                        put("success", JsonPrimitive(true))

                                        // Handle different result data types
                                        when (val resultData = result.result) {
                                            is StringResultData ->
                                                    put("data", JsonPrimitive(resultData.value))
                                            is BooleanResultData ->
                                                    put("data", JsonPrimitive(resultData.value))
                                            is IntResultData ->
                                                    put("data", JsonPrimitive(resultData.value))
                                            else -> {
                                                // using toJson methodget JSON string
                                                val jsonString = resultData.toJson()
                                                try {
                                                    put("data", Json.parseToJsonElement(jsonString))
                                                } catch (e: Exception) {
                                                    put("data", JsonPrimitive(jsonString))
                                                }
                                            }
                                        }
                                    }
                            )
                    resultJson
                } else {
                    // Return error as JSON
                    Json.encodeToString(
                            JsonElement.serializer(),
                            buildJsonObject {
                                put("success", JsonPrimitive(false))
                                put("error", JsonPrimitive(result.error ?: "Unknown error"))
                            }
                    )
                }
            } catch (e: Exception) {
                AppLogger.e(TAG, "[Sync] Error in tool call: ${e.message}", e)
                return Json.encodeToString(
                        JsonElement.serializer(),
                        buildJsonObject {
                            put("success", JsonPrimitive(false))
                            put("error", JsonPrimitive("Error: ${e.message}"))
                        }
                )
            }
        }

        @JavascriptInterface
        fun callToolAsync(
                callbackId: String,
                toolType: String,
                toolName: String,
                paramsJson: String
        ) {
            try {
                // parseparameters
                val params = mutableMapOf<String, String>()
                val jsonObject = JSONObject(paramsJson)
                jsonObject.keys().forEach { key ->
                    params[key] = jsonObject.opt(key)?.toString() ?: ""
                }

                AppLogger.d(
                        TAG,
                        "[Async] JavaScript tool call: $toolType:$toolName with params: $params, callbackId: $callbackId"
                )

                // parametersverify
                if (toolName.isEmpty()) {
                    AppLogger.e(TAG, "Tool name cannot be empty")
                    val errorJson =
                            Json.encodeToString(
                                    JsonElement.serializer(),
                                    buildJsonObject {
                                        put("success", JsonPrimitive(false))
                                        put("error", JsonPrimitive("Tool name cannot be empty"))
                                    }
                            )
                    sendToolResult(callbackId, errorJson, true)
                    return
                }

                // buildtoolparameters
                val toolParameters =
                        params.map { (name, value) -> ToolParameter(name = name, value = value) }

                val fullToolName =
                        if (toolType.isNotEmpty() && toolType != "default") {
                            "$toolType:$toolName"
                        } else {
                            toolName
                        }

                val aiTool = AITool(name = fullToolName, parameters = toolParameters)

                AppLogger.d(TAG, "Executing tool (async): $fullToolName")

                Thread {
                            try {
                                val result = toolHandler.executeTool(aiTool)

                                if (result.success) {
                                    val resultString = result.result.toString()
                                    AppLogger.d(
                                            TAG,
                                            "[Async] Tool execution succeeded: ${resultString.take(1000)}${if (resultString.length > 1000) "..." else ""}"
                                    )
                                    // sendsuccessresultcallback
                                    val resultJson =
                                            Json.encodeToString(
                                                    JsonElement.serializer(),
                                                    buildJsonObject {
                                                        put("success", JsonPrimitive(true))

                                                        // Handle different result data types
                                                        when (val resultData = result.result) {
                                                            is BinaryResultData -> {
                                                                if (resultData.value.size > BINARY_DATA_THRESHOLD) {
                                                                    val handle = UUID.randomUUID().toString()
                                                                    binaryDataRegistry[handle] = resultData.value
                                                                    AppLogger.d(TAG, "[Async] Stored large binary data with handle: $handle")
                                                                    put("data", JsonPrimitive("$BINARY_HANDLE_PREFIX$handle"))
                                                                } else {
                                                                    put("data", JsonPrimitive(Base64.encodeToString(resultData.value, Base64.NO_WRAP)))
                                                                }
                                                                put("dataType", JsonPrimitive("base64")) // Keep dataType for JS compatibility
                                                            }
                                                            is StringResultData ->
                                                                    put(
                                                                            "data",
                                                                            JsonPrimitive(
                                                                                    resultData.value
                                                                            )
                                                                    )
                                                            is BooleanResultData ->
                                                                    put(
                                                                            "data",
                                                                            JsonPrimitive(
                                                                                    resultData.value
                                                                            )
                                                                    )
                                                            is IntResultData ->
                                                                    put(
                                                                            "data",
                                                                            JsonPrimitive(
                                                                                    resultData.value
                                                                            )
                                                                    )
                                                            else -> {
                                                                // using toJson methodget JSON string
                                                                val jsonString = resultData.toJson()
                                                                try {
                                                                    put(
                                                                            "data",
                                                                            Json.parseToJsonElement(
                                                                                    jsonString
                                                                            )
                                                                    )
                                                                } catch (e: Exception) {
                                                                    put(
                                                                            "data",
                                                                            JsonPrimitive(
                                                                                    jsonString
                                                                            )
                                                                    )
                                                                }
                                                            }
                                                        }
                                                    }
                                            )
                                    sendToolResult(callbackId, resultJson, false)
                                } else {
                                    AppLogger.e(TAG, "[Async] Tool execution failed: ${result.error}")
                                    // senderrorresultcallback
                                    val errorJson =
                                            Json.encodeToString(
                                                    JsonElement.serializer(),
                                                    buildJsonObject {
                                                        put("success", JsonPrimitive(false))
                                                        put(
                                                                "error",
                                                                JsonPrimitive(
                                                                        result.error
                                                                                ?: "Unknown error"
                                                                )
                                                        )
                                                    }
                                            )
                                    sendToolResult(callbackId, errorJson, true)
                                }
                            } catch (e: Exception) {
                                AppLogger.e(TAG, "[Async] Error in async tool execution: ${e.message}", e)
                                // sendexceptionresultcallback
                                val errorJson =
                                        Json.encodeToString(
                                                JsonElement.serializer(),
                                                buildJsonObject {
                                                    put("success", JsonPrimitive(false))
                                                    put(
                                                            "error",
                                                            JsonPrimitive("Error: ${e.message}")
                                                    )
                                                }
                                        )
                                sendToolResult(callbackId, errorJson, true)
                            }
                        }
                        .start()
            } catch (e: Exception) {
                AppLogger.e(TAG, "[Async] Error setting up async tool call: ${e.message}", e)
                val errorJson =
                        Json.encodeToString(
                                JsonElement.serializer(),
                                buildJsonObject {
                                    put("success", JsonPrimitive(false))
                                    put("error", JsonPrimitive("Error: ${e.message}"))
                                }
                        )
                sendToolResult(callbackId, errorJson, true)
            }
        }

        private fun sendToolResult(callbackId: String, result: String, isError: Boolean) {
            ContextCompat.getMainExecutor(context).execute {
                try {
                    // Check if the result is already a valid JSON literal (object, array, or quoted string).
                    val trimmedResult = result.trim()
                    val isJsonLiteral = (trimmedResult.startsWith("{") && trimmedResult.endsWith("}")) ||
                                        (trimmedResult.startsWith("[") && trimmedResult.endsWith("]")) ||
                                        (trimmedResult.startsWith("\"") && trimmedResult.endsWith("\""))

                    val jsCode =
                            if (isJsonLiteral) {
                                """
                            if (typeof window['$callbackId'] === 'function') {
                                window['$callbackId']($result, $isError);
                            } else {
                                console.error("Callback not found: $callbackId");
                            }
                        """.trimIndent()
                            } else {
                                // For plain strings or other primitives, escape and wrap in quotes for JS.
                                val escapedResult =
                                        result.replace("\\", "\\\\")
                                                .replace("\"", "\\\"")
                                                .replace("\n", "\\n")
                                                .replace("\r", "\\r")
                                """
                            if (typeof window['$callbackId'] === 'function') {
                                window['$callbackId']("$escapedResult", $isError);
                            } else {
                                console.error("Callback not found: $callbackId");
                            }
                        """.trimIndent()
                            }
                    webView?.evaluateJavascript(jsCode, null)
                } catch (e: Exception) {
                    AppLogger.e(TAG, "Error sending tool result to JavaScript: ${e.message}", e)
                }
            }
        }

        @JavascriptInterface
        fun setResult(result: String) {
            try {
                AppLogger.d(
                        TAG,
                        "Setting result from JavaScript: result=${result.take(500)}, length=${result.length}, callback=${resultCallback != null}, isDone=${resultCallback?.isDone}"
                )

                if (resultCallback == null) {
                    AppLogger.e(TAG, "Result callback is null when trying to complete")
                    return
                }

                if (resultCallback!!.isDone) {
                    AppLogger.w(TAG, "Result callback is already completed when trying to set result")
                    return
                }

                ContextCompat.getMainExecutor(context).execute {
                    try {
                        // backsuccessresult
                        if (!resultCallback!!.isDone) {
                            AppLogger.d(TAG, "Actually completing the result callback")
                            resultCallback!!.complete(result)
                        } else {
                            AppLogger.w(TAG, "Callback became complete between check and execution")
                        }
                    } catch (e: Exception) {
                        AppLogger.e(TAG, "Error completing result on main thread: ${e.message}", e)
                        if (!resultCallback!!.isDone) {
                            resultCallback!!.completeExceptionally(e)
                        }
                    }
                }
            } catch (e: Exception) {
                AppLogger.e(TAG, "Error setting result: ${e.message}", e)
                resultCallback?.completeExceptionally(e)
            }
        }

        @JavascriptInterface
        fun setError(error: String) {
            try {
                AppLogger.d(
                        TAG,
                        "Setting error from JavaScript: $error, callback=${resultCallback != null}, isDone=${resultCallback?.isDone}"
                )

                var logMessage = error
                try {
                    if (error.startsWith("{") && error.endsWith("}")) {
                        val errorJson = JSONObject(error)
                        if (errorJson.has("formatted")) {
                            logMessage = errorJson.getString("formatted")
                        } else if (errorJson.has("error") && errorJson.has("message")) {
                            val errorType = errorJson.getString("error")
                            val errorMsg = errorJson.getString("message")
                            logMessage = "$errorType: $errorMsg"

                            if (errorJson.has("details")) {
                                val details = errorJson.getJSONObject("details")
                                if (details.has("fileName") && details.has("lineNumber")) {
                                    logMessage +=
                                            "\nAt ${details.getString("fileName")}:${details.getString("lineNumber")}"
                                }
                                if (details.has("stack")) {
                                    logMessage += "\nStack: ${details.getString("stack")}"
                                }
                            }
                        }
                    }
                } catch (e: Exception) {
                    AppLogger.d(TAG, "Error parsing error message as JSON: ${e.message}")
                }

                AppLogger.e(TAG, "JS ERROR: $logMessage")

                if (resultCallback == null) {
                    AppLogger.e(TAG, "Result callback is null when trying to complete with error")
                    return
                }

                if (resultCallback!!.isDone) {
                    AppLogger.w(TAG, "Result callback is already completed when trying to set error")
                    return
                }

                ContextCompat.getMainExecutor(context).execute {
                    // backerrorresult
                    if (!resultCallback!!.isDone) {
                        resultCallback!!.complete("Error: $error")
                    }
                }
            } catch (e: Exception) {
                AppLogger.e(TAG, "Error setting error result: ${e.message}", e)
                resultCallback?.completeExceptionally(e)
            }
        }

        @JavascriptInterface
        fun logInfo(message: String) {
            AppLogger.i(TAG, "JS: $message")
        }

        @JavascriptInterface
        fun logError(message: String) {
            AppLogger.e(TAG, "JS ERROR: $message")
        }

        @JavascriptInterface
        fun logDebug(message: String, data: String) {
            AppLogger.d(TAG, "JS DEBUG: $message | $data")
        }

        @JavascriptInterface
        fun reportError(
                errorType: String,
                errorMessage: String,
                errorLine: Int,
                errorStack: String
        ) {
            AppLogger.e(
                    TAG,
                    "DETAILED JS ERROR: \nType: $errorType\nMessage: $errorMessage\nLine: $errorLine\nStack: $errorStack"
            )
        }
    }

    fun destroy() {
        try {
            resultCallback?.complete("Engine destroyed")
            resultCallback = null
            intermediateResultCallback = null

            toolCallbacks.forEach { (_, future) ->
                if (!future.isDone) {
                    future.complete("Engine destroyed")
                }
            }
            toolCallbacks.clear()

            bitmapRegistry.values.forEach { it.recycle() }
            bitmapRegistry.clear()

            binaryDataRegistry.clear()

            ContextCompat.getMainExecutor(context).execute {
                try {
                    webView?.apply {
                        removeJavascriptInterface("NativeInterface")
                        loadUrl("about:blank")
                        clearHistory()
                        clearCache(true)
                        destroy()
                    }
                    webView = null
                } catch (e: Exception) {
                    AppLogger.e(TAG, "Error destroying WebView: ${e.message}", e)
                }
            }
        } catch (e: Exception) {
            AppLogger.e(TAG, "Error during JsEngine destruction: ${e.message}", e)
        }
    }

    private fun handleException(e: Exception): String {
        AppLogger.e(TAG, "JsEngine exception: ${e.message}", e)

        try {
            resetState()
        } catch (resetEx: Exception) {
            AppLogger.e(TAG, "Failed to reset state after exception: ${resetEx.message}", resetEx)
        }

        return "Error: ${e.message}"
    }

    fun diagnose() {
        try {
            AppLogger.d(TAG, "=== JsEngine Diagnostics ===")
            AppLogger.d(TAG, "WebView initialized: ${webView != null}")
            AppLogger.d(TAG, "Result callback: ${resultCallback?.isDone ?: "null"}")
            AppLogger.d(TAG, "Tool callbacks pending: ${toolCallbacks.size}")

            // checkWebViewstate
            if (webView != null) {
                ContextCompat.getMainExecutor(context).execute {
                    webView?.evaluateJavascript(
                            """
                        (function() {
                            var result = {
                                memory: (window.performance && window.performance.memory) 
                                    ? {
                                        totalJSHeapSize: window.performance.memory.totalJSHeapSize,
                                        usedJSHeapSize: window.performance.memory.usedJSHeapSize,
                                        jsHeapSizeLimit: window.performance.memory.jsHeapSizeLimit
                                      } 
                                    : "Not available",
                                timers: "Unable to count"
                            };
                            
                            try {
                                var count = 0;
                                var id = setTimeout(function(){}, 0);
                                clearTimeout(id);
                                result.timers = id;
                            } catch(e) {}
                            
                            return JSON.stringify(result);
                        })();
                    """
                    ) { diagResult -> AppLogger.d(TAG, "WebView diagnostics: $diagResult") }
                }
            }

            AppLogger.d(TAG, "=========================")
        } catch (e: Exception) {
            AppLogger.e(TAG, "Error during diagnostics: ${e.message}", e)
        }
    }
}

private fun loadPakoJs(context: Context): String {
    return try {
        context.assets.open("js/pako.js").bufferedReader().use { it.readText() }
    } catch (e: Exception) {
        AppLogger.e("JsEngine", "Failed to load pako.js", e)
        "// pako.js failed to load"
    }
}

private fun loadCryptoJs(context: Context): String {
    return try {
        context.assets.open("js/CryptoJS.js").bufferedReader().use { it.readText() }
    } catch (e: Exception) {
        AppLogger.e("JsEngine", "Failed to load CryptoJS.js", e)
        "// CryptoJS.js failed to load"
    }
}

private fun loadJimpJs(context: Context): String {
    return try {
        context.assets.open("js/Jimp.js").bufferedReader().use { it.readText() }
    } catch (e: Exception) {
        AppLogger.e("JsEngine", "Failed to load Jimp.js", e)
        "// Jimp.js failed to load"
    }
}
