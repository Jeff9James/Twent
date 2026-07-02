package com.ai.assistance.operit.ui.features.token.webview

import com.ai.assistance.operit.ui.features.token.network.DeepseekApiConstants

/** 用于WebView中执行的JavaScript脚本 */
object JsScripts {
    /** 获取页面详细信息的脚本 */
    fun getPageInfoScript(): String {
        return """
            (function() {
                console.log('收集页面信息');
                
                // 页面基本信息
                const basicInfo = {
                    url: window.location.href,
                    title: document.title,
                    readyState: document.readyState,
                    referrer: document.referrer,
                    domain: document.domain
                };
                
                // DOM信息
                const domInfo = {
                    bodyExists: !!document.body,
                    headExists: !!document.head,
                    bodyChildCount: document.body ? document.body.childElementCount : 0,
                    scriptCount: document.scripts ? document.scripts.length : 0,
                    iframeCount: document.getElementsByTagName('iframe').length
                };

                // 汇总信息
                const pageInfo = {
                    basicInfo: basicInfo,
                    domInfo: domInfo,
                    timestamp: new Date().toISOString()
                };
                
                console.log('页面信息:', JSON.stringify(pageInfo));
                return JSON.stringify(pageInfo);
            })();
        """.trimIndent()
    }

    /** 获取API密钥的脚本 */
    fun getApiKeysScript(): String {
        return """
            (function() {
                console.log('Getting authorization token');
                
                // Utility function to safely get localStorage or sessionStorage
                function getFromStorage(key) {
                    try {
                        // Try localStorage first
                        if (localStorage.getItem(key)) {
                            return localStorage.getItem(key);
                        }
                        // Then try sessionStorage
                        if (sessionStorage.getItem(key)) {
                            return sessionStorage.getItem(key);
                        }
                        return null;
                    } catch (e) {
                        console.error('Storage access error:', e);
                        return null;
                    }
                }
                
                // Look for token in common storage keys
                let token = getFromStorage('token') || 
                            getFromStorage('auth_token') || 
                            getFromStorage('accessToken') ||
                            getFromStorage('id_token') ||
                            getFromStorage('access_token');
                
                // If no token found in storage, abort — never use a hardcoded fallback
                if (!token) {
                    console.error('No auth token found in storage');
                    Android.onError("No auth token found. Please sign in to DeepSeek first.");
                    return;
                }
                
                console.log('Token found (length: ' + token.length + ')');
                
                fetch('${DeepseekApiConstants.DEEPSEEK_GET_API_KEYS_URL}', {
                    method: 'GET',
                    headers: {
                        'Content-Type': 'application/json',
                        'Accept': 'application/json',
                        'Authorization': 'Bearer ' + token
                    },
                    credentials: 'include'
                })
                .then(response => {
                    console.log('Response status:', response.status);
                    console.log('Response headers:', JSON.stringify(Array.from(response.headers.entries())));
                    return response.text();
                })
                .then(text => {
                    console.log('Raw response:', text.substring(0, 100) + '...');
                    try {
                        const data = JSON.parse(text);
                        console.log('Received data:', JSON.stringify(data));
                        
                        // 预处理数据，只提取所需的API密钥信息
                        let apiKeys = [];
                        
                        // 尝试从data.api_keys中提取
                        if (data.data && Array.isArray(data.data.api_keys)) {
                            apiKeys = data.data.api_keys.map(key => ({
                                name: key.name,
                                sensitive_id: key.sensitive_id,
                                created_at: key.created_at,
                                last_use: key.last_use,
                                tracking_id: key.tracking_id
                            }));
                            console.log('Extracted ' + apiKeys.length + ' API keys from data.api_keys');
                        } 
                        // 如果找不到，尝试从data.biz_data.api_keys中提取
                        else if (data.data && data.data.biz_data && Array.isArray(data.data.biz_data.api_keys)) {
                            apiKeys = data.data.biz_data.api_keys.map(key => ({
                                name: key.name,
                                sensitive_id: key.sensitive_id,
                                created_at: key.created_at,
                                last_use: key.last_use,
                                tracking_id: key.tracking_id
                            }));
                            console.log('Extracted ' + apiKeys.length + ' API keys from data.biz_data.api_keys');
                        }
                        
                        // 如果没有找到任何API密钥
                        if (apiKeys.length === 0) {
                            console.log('No API keys found in response');
                            Android.onError("找不到API密钥数据");
                            return;
                        }
                        
                        // 将所有的密钥一次性发送，而不是分批
                        try {
                            const simplifiedResult = {
                                api_keys: apiKeys
                            };
                            console.log('Sending all ' + apiKeys.length + ' keys at once');
                            Android.onKeysReceived(JSON.stringify(simplifiedResult));
                        } catch (e) {
                            console.error('Error sending keys to Android:', e);
                            Android.onError("发送API密钥到Android失败: " + e.toString());
                        }
                    } catch (e) {
                        console.error('JSON parse error:', e);
                        Android.onError("JSON解析错误: " + e.toString());
                    }
                })
                .catch(error => {
                    console.error('Fetch error:', error);
                    Android.onError(error.toString());
                });
            })();
        """.trimIndent()
    }

    /** 删除API密钥的脚本 */
    fun deleteKeyScript(trackingId: String): String {
        return """
            (function() {
                console.log('Deleting API key with tracking ID:', '${trackingId}');
                
                // Get token from storage
                function getFromStorage(key) {
                    try {
                        if (localStorage.getItem(key)) return localStorage.getItem(key);
                        if (sessionStorage.getItem(key)) return sessionStorage.getItem(key);
                        return null;
                    } catch (e) { return null; }
                }
                
                let token = getFromStorage('token') || 
                            getFromStorage('auth_token') || 
                            getFromStorage('accessToken') ||
                            getFromStorage('id_token') ||
                            getFromStorage('access_token');
                
                // If no token found in storage, abort — never use a hardcoded fallback
                if (!token) {
                    console.error('No auth token found in storage');
                    Android.onError("No auth token found. Please sign in to DeepSeek first.");
                    return;
                }
                
                fetch('${DeepseekApiConstants.DEEPSEEK_DELETE_API_KEY_URL}', {
                    method: 'POST',
                    headers: {
                        'Content-Type': 'application/json',
                        'Accept': 'application/json',
                        'Authorization': 'Bearer ' + token
                    },
                    body: JSON.stringify({tracking_id: '${trackingId}'}),
                    credentials: 'include'
                })
                .then(response => {
                    console.log('Delete key response status:', response.status);
                    return response.json();
                })
                .then(data => {
                    console.log('Delete key response data:', JSON.stringify(data));
                    Android.onKeyDeleted(data.code === 0);
                })
                .catch(error => {
                    console.error('Delete key error:', error);
                    Android.onError(error.toString());
                });
            })();
        """.trimIndent()
    }

    /** 获取授权令牌的脚本 */
    fun getAuthTokenScript(): String {
        return """
            (function() {
                // 尝试获取当前页面上的token信息
                console.log('Trying to extract authorization token from page');
                
                // 检查document.cookie
                console.log('Cookies:', document.cookie);
                
                // 检查localStorage
                try {
                    console.log('localStorage keys:', Object.keys(localStorage).join(', '));
                    for (var i = 0; i < Object.keys(localStorage).length; i++) {
                        var key = Object.keys(localStorage)[i];
                        var value = localStorage.getItem(key);
                        if (value && value.length > 20 && value.length < 300) {
                            console.log('localStorage[' + key + ']: length=' + value.length);
                        }
                    }
                } catch (e) {
                    console.error('localStorage error:', e);
                }
                
                // 检查sessionStorage
                try {
                    console.log('sessionStorage keys:', Object.keys(sessionStorage).join(', '));
                    for (var i = 0; i < Object.keys(sessionStorage).length; i++) {
                        var key = Object.keys(sessionStorage)[i];
                        var value = sessionStorage.getItem(key);
                        if (value && value.length > 20 && value.length < 300) {
                            console.log('sessionStorage[' + key + ']: length=' + value.length);
                        }
                    }
                } catch (e) {
                    console.error('sessionStorage error:', e);
                }
                
                return "done";
            })();
        """.trimIndent()
    }

    /** Inject token extractor script — REMOVED for security.
     *
     * The original implementation monkey-patched window.fetch to intercept
     * Bearer tokens and store them in localStorage. This was a credential-
     * stealing pattern and has been removed. Tokens should be obtained
     * through proper OAuth flows, not by patching global JS functions.
     */
    fun injectTokenExtractorScript(): String {
        return "(function() { console.log('Token extraction disabled for security'); })();"
    }
}
