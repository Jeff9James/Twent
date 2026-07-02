/*
METADATA
{
    "name": "network_test",
    "description": { "zh": "testtoolset，based onOkHttp3requestfeature，includingGET、POST、PUT、DELETErequestmethod，withandrequesttimeoutsettings、and。supportmanytypedataformat，attestAPIinterfaceandcan。", "en": "Network testing tools based on OkHttp3. Provides GET/POST/PUT/DELETE requests, timeout settings, redirect control, and interceptor management. Supports multiple data formats for API testing and connectivity diagnostics." },
    "tools": [
        {
            "name": "http_get",
            "description": { "zh": "sendHTTP GETrequest", "en": "Send an HTTP GET request." },
            "parameters": [
                {
                    "name": "url",
                    "description": { "zh": "requestURL", "en": "Request URL." },
                    "type": "string",
                    "required": true
                },
                {
                    "name": "headers",
                    "description": { "zh": "request", "en": "Request headers." },
                    "type": "object",
                    "required": false
                }
            ]
        },
        {
            "name": "http_post",
            "description": { "zh": "sendHTTP POSTrequest", "en": "Send an HTTP POST request." },
            "parameters": [
                {
                    "name": "url",
                    "description": { "zh": "requestURL", "en": "Request URL." },
                    "type": "string",
                    "required": true
                },
                {
                    "name": "body",
                    "description": { "zh": "request", "en": "Request body." },
                    "type": "object",
                    "required": true
                },
                {
                    "name": "headers",
                    "description": { "zh": "request", "en": "Request headers." },
                    "type": "object",
                    "required": false
                },
                {
                    "name": "body_type",
                    "description": { "zh": "requesttype，support'text'、'json'、'form'、'multipart'", "en": "Body type: 'text', 'json', 'form', or 'multipart'." },
                    "type": "string",
                    "required": false
                }
            ]
        },
        {
            "name": "http_put",
            "description": { "zh": "sendHTTP PUTrequest", "en": "Send an HTTP PUT request." },
            "parameters": [
                {
                    "name": "url",
                    "description": { "zh": "requestURL", "en": "Request URL." },
                    "type": "string",
                    "required": true
                },
                {
                    "name": "body",
                    "description": { "zh": "request", "en": "Request body." },
                    "type": "object",
                    "required": true
                },
                {
                    "name": "headers",
                    "description": { "zh": "request", "en": "Request headers." },
                    "type": "object",
                    "required": false
                },
                {
                    "name": "body_type",
                    "description": { "zh": "requesttype，support'text'、'json'、'form'、'multipart'", "en": "Body type: 'text', 'json', 'form', or 'multipart'." },
                    "type": "string",
                    "required": false
                }
            ]
        },
        {
            "name": "http_delete",
            "description": { "zh": "sendHTTP DELETErequest", "en": "Send an HTTP DELETE request." },
            "parameters": [
                {
                    "name": "url",
                    "description": { "zh": "requestURL", "en": "Request URL." },
                    "type": "string",
                    "required": true
                },
                {
                    "name": "headers",
                    "description": { "zh": "request", "en": "Request headers." },
                    "type": "object",
                    "required": false
                }
            ]
        },
        {
            "name": "config_client",
            "description": { "zh": "configurationHTTP", "en": "Configure the HTTP client." },
            "parameters": [
                {
                    "name": "connect_timeout",
                    "description": { "zh": "timeoutwhenbetween()", "en": "Connection timeout (milliseconds)." },
                    "type": "number",
                    "required": false
                },
                {
                    "name": "read_timeout",
                    "description": { "zh": "timeoutwhenbetween()", "en": "Read timeout (milliseconds)." },
                    "type": "number",
                    "required": false
                },
                {
                    "name": "write_timeout",
                    "description": { "zh": "timeoutwhenbetween()", "en": "Write timeout (milliseconds)." },
                    "type": "number",
                    "required": false
                },
                {
                    "name": "follow_redirects",
                    "description": { "zh": "yesno", "en": "Whether to follow redirects." },
                    "type": "boolean",
                    "required": false
                },
                {
                    "name": "retry_on_failure",
                    "description": { "zh": "yesnoinfailedwhenretry", "en": "Whether to retry on connection failure." },
                    "type": "boolean",
                    "required": false
                }
            ]
        },
        {
            "name": "ping_test",
            "description": { "zh": "testandURL", "en": "Test network connectivity to a specified URL." },
            "parameters": [
                {
                    "name": "url",
                    "description": { "zh": "wanttestURL", "en": "URL to test." },
                    "type": "string",
                    "required": true
                },
                {
                    "name": "count",
                    "description": { "zh": "testnext", "en": "Number of test attempts." },
                    "type": "number",
                    "required": false
                }
            ]
        },
        {
            "name": "test_all",
            "description": { "zh": "test", "en": "Run all network tests." },
            "parameters": []
        }
    ]
}
*/

const networkTest = (function () {
    let defaultClient = OkHttp.newClient();

    let clientConfig: OkHttpConfig = {
        timeouts: {
            connect: 10000,
            read: 10000,
            write: 10000
        },
        followRedirects: true,
        retryOnConnectionFailure: true,
        interceptors: []
    };

    /**
     * @param params - configurationparameters
     */
    async function config_client(params: {
        connect_timeout?: number,
        read_timeout?: number,
        write_timeout?: number,
        follow_redirects?: boolean,
        retry_on_failure?: boolean
    }): Promise<any> {
        try {
            // updateconfiguration
            if (params.connect_timeout !== undefined) {
                clientConfig.timeouts.connect = params.connect_timeout;
            }
            if (params.read_timeout !== undefined) {
                clientConfig.timeouts.read = params.read_timeout;
            }
            if (params.write_timeout !== undefined) {
                clientConfig.timeouts.write = params.write_timeout;
            }
            if (params.follow_redirects !== undefined) {
                clientConfig.followRedirects = params.follow_redirects;
            }
            if (params.retry_on_failure !== undefined) {
                clientConfig.retryOnConnectionFailure = params.retry_on_failure;
            }

            const builder = OkHttp.newBuilder()
                .connectTimeout(clientConfig.timeouts.connect)
                .readTimeout(clientConfig.timeouts.read)
                .writeTimeout(clientConfig.timeouts.write)
                .followRedirects(clientConfig.followRedirects)
                .retryOnConnectionFailure(clientConfig.retryOnConnectionFailure);

            if (clientConfig.interceptors.length > 0) {
                for (const interceptor of clientConfig.interceptors) {
                    builder.addInterceptor(interceptor);
                }
            }

            defaultClient = builder.build();

            return {
                success: true,
                message: "HTTPconfigurationalreadyupdate",
                config: {
                    ...clientConfig
                }
            };
        } catch (error) {
            throw new Error(`configurationHTTPfailed: ${error.message}`);
        }
    }

    /**
     * sendHTTP GETrequest
     * @param params - requestparameters
     */
    async function http_get(params: { url: string, headers?: Record<string, string> }): Promise<any> {
        try {
            if (!params.url) {
                throw new Error("URLnotcanfornull");
            }

            console.log(`sendGETrequest: ${params.url}`);
            console.log(`request: ${JSON.stringify(params.headers || {})}`);

            const request = defaultClient.newRequest()
                .url(params.url)
                .method('GET');

            if (params.headers) {
                request.headers(params.headers);
            }

            const response = await request.build().execute();

            // backresult
            const result = await formatResponse(response);

            console.log(`\n🟢 GETrequestdone: ${params.url}`);
            console.log(`🟢 state: ${result.status_code} ${result.status_message}`);
            if (result.json) {
                console.log(`🟢 backdatatype: ${Array.isArray(result.json) ? 'array' : (typeof result.json === 'object' ? 'object' : typeof result.json)}`);
            }
            console.log(`🟢 responselargesmall: ${result.content_length} section\n`);

            return result;
        } catch (error) {
            throw new Error(`GETrequest failed: ${error.message}`);
        }
    }

    /**
     * sendHTTP POSTrequest
     * @param params - requestparameters
     */
    async function http_post(params: {
        url: string,
        body: any,
        headers?: Record<string, string>,
        body_type?: 'text' | 'json' | 'form' | 'multipart'
    }): Promise<any> {
        try {
            if (!params.url) {
                throw new Error("URLnotcanfornull");
            }

            if (params.body === undefined) {
                throw new Error("requestnotcanfornull");
            }

            console.log(`sendPOSTrequest: ${params.url}`);

            const request = defaultClient.newRequest()
                .url(params.url)
                .method('POST');

            if (params.headers) {
                request.headers(params.headers);
            }

            const bodyType = params.body_type || 'json';
            request.body(params.body, bodyType);

            const response = await request.build().execute();

            // backresult
            return await formatResponse(response);
        } catch (error) {
            throw new Error(`POSTrequest failed: ${error.message}`);
        }
    }

    /**
     * sendHTTP PUTrequest
     * @param params - requestparameters
     */
    async function http_put(params: {
        url: string,
        body: any,
        headers?: Record<string, string>,
        body_type?: 'text' | 'json' | 'form' | 'multipart'
    }): Promise<any> {
        try {
            if (!params.url) {
                throw new Error("URLnotcanfornull");
            }

            if (params.body === undefined) {
                throw new Error("requestnotcanfornull");
            }

            console.log(`sendPUTrequest: ${params.url}`);

            const request = defaultClient.newRequest()
                .url(params.url)
                .method('PUT');

            if (params.headers) {
                request.headers(params.headers);
            }

            const bodyType = params.body_type || 'json';
            request.body(params.body, bodyType);

            const response = await request.build().execute();

            // backresult
            return await formatResponse(response);
        } catch (error) {
            throw new Error(`PUTrequest failed: ${error.message}`);
        }
    }

    /**
     * sendHTTP DELETErequest
     * @param params - requestparameters
     */
    async function http_delete(params: { url: string, headers?: Record<string, string> }): Promise<any> {
        try {
            if (!params.url) {
                throw new Error("URLnotcanfornull");
            }

            console.log(`sendDELETErequest: ${params.url}`);

            const request = defaultClient.newRequest()
                .url(params.url)
                .method('DELETE');

            if (params.headers) {
                request.headers(params.headers);
            }

            const response = await request.build().execute();

            // backresult
            return await formatResponse(response);
        } catch (error) {
            throw new Error(`DELETErequest failed: ${error.message}`);
        }
    }

    /**
     * formatresponseresult
     * @param response - OkHttpresponse
     */
    async function formatResponse(response: OkHttpResponse): Promise<any> {
        try {
            let responseBody = '';
            let jsonData: any = undefined;

            // getresponsetext
            responseBody = response.content;
            console.log(`\n===== responsecontentstart =====`);
            console.log(`state: ${response.statusCode} ${response.statusMessage}`);
            console.log(`contenttype: ${response.contentType || 'unknown'}`);

            if (responseBody && responseBody.length < 1000) {
                console.log(`response:\n${responseBody}`);
            } else if (responseBody) {
                console.log(`response():\n${responseBody.substring(0, 500)}...`);
                console.log(`[completelong: ${responseBody.length} ]`);
            } else {
                console.log(`responsefornull`);
            }

            if (response.contentType && response.contentType.includes('application/json')) {
                try {
                    jsonData = response.json();
                    if (jsonData) {
                        if (Array.isArray(jsonData)) {
                            console.log(`- arraydata, long: ${(jsonData as any[]).length}`);
                            if ((jsonData as any[]).length > 0) {
                                console.log(`- item: ${JSON.stringify(jsonData[0]).substring(0, 100)}${JSON.stringify(jsonData[0]).length > 100 ? '...' : ''}`);
                            }
                        } else if (typeof jsonData === 'object') {
                            const keys = Object.keys(jsonData);
                            console.log(`- objectdata, field: ${keys.length}`);
                            console.log(`- fieldlist: ${keys.slice(0, 5).join(', ')}${keys.length > 5 ? '...' : ''}`);
                            if (keys.length > 0) {
                                const sampleKey = keys[0];
                                const sampleValue = JSON.stringify(jsonData[sampleKey]);
                                console.log(`-  "${sampleKey}": ${sampleValue.substring(0, 60)}${sampleValue.length > 60 ? '...' : ''}`);
                            }

                            console.log(`\nJSONcompletedata:`);
                            console.log(JSON.stringify(jsonData, undefined, 2));
                        } else {
                            console.log(`- typedata: ${JSON.stringify(jsonData).substring(0, 100)}`);
                        }
                    }
                } catch (e) {
                    console.warn("responsecontentnotyesvalidJSONformat");
                }
            }
            console.log(`===== responsecontentendend =====\n`);

            return {
                success: response.isSuccessful(),
                status_code: response.statusCode,
                status_message: response.statusMessage,
                headers: response.headers,
                content_type: response.contentType,
                content_length: response.size,
                body: responseBody,
                json: jsonData,
                time_info: {
                    timestamp: new Date().toISOString()
                }
            };
        } catch (error) {
            console.error(`formatresponseoutwrong: ${error.message}`);
            return {
                success: false,
                error: `formatresponseoutwrong: ${error.message}`
            };
        }
    }

    /**
     * @param params - testparameters
     */
    async function ping_test(params: { url: string, count?: number }): Promise<any> {
        try {
            if (!params.url) {
                throw new Error("URLnotcanfornull");
            }

            const count = params.count || 3;
            const results: Array<{
                attempt: number;
                success: boolean;
                time_ms: number;
                status?: number;
                error?: string;
            }> = [];
            let totalTime = 0;
            let successCount = 0;
            let failCount = 0;

            console.log(`startPingtest: ${params.url}, next: ${count}`);

            for (let i = 0; i < count; i++) {
                const startTime = Date.now();
                try {
                    const request = defaultClient.newRequest()
                        .url(params.url)
                        .method('HEAD')
                        .build();

                    const response = await request.execute();
                    const endTime = Date.now();
                    const elapsed = endTime - startTime;

                    totalTime += elapsed;
                    successCount++;

                    results.push({
                        attempt: i + 1,
                        success: true,
                        time_ms: elapsed,
                        status: response.statusCode
                    });

                    console.log(`Ping #${i + 1}: ${elapsed}ms, state: ${response.statusCode}`);

                    if (i < count - 1) {
                        await sleep(500);
                    }
                } catch (error) {
                    const endTime = Date.now();
                    const elapsed = endTime - startTime;
                    failCount++;

                    results.push({
                        attempt: i + 1,
                        success: false,
                        time_ms: elapsed,
                        error: error.message
                    });

                    console.log(`Ping #${i + 1}: failed, error: ${error.message}`);

                    if (i < count - 1) {
                        await sleep(500);
                    }
                }
            }

            const avgTime = successCount > 0 ? totalTime / successCount : 0;

            return {
                url: params.url,
                success: successCount > 0,
                summary: {
                    total_count: count,
                    success_count: successCount,
                    fail_count: failCount,
                    success_rate: `${(successCount / count * 100).toFixed(1)}%`,
                    average_time: `${avgTime.toFixed(2)}ms`
                },
                detail_results: results
            };
        } catch (error) {
            throw new Error(`Pingtestfailed: ${error.message}`);
        }
    }

    /**
     */
    async function sleep(ms: number | string): Promise<void> {
        const sleepTime = Number(ms);
        if (isNaN(sleepTime)) {
            throw new Error("invalidwaitwhenbetween");
        }
        return new Promise(resolve => setTimeout(resolve, sleepTime));
    }

    /**
     */
    async function test_all(): Promise<any> {
        try {
            console.log("startfeaturetest...");

            const results: {
                config?: any;
                ping?: any;
                get?: any;
                post?: any;
                put?: any;
                delete?: any;
            } = {};

            console.log("testconfiguration...");
            try {
                const configResult = await config_client({
                    connect_timeout: 8000,
                    read_timeout: 8000,
                    write_timeout: 8000,
                    follow_redirects: true,
                    retry_on_failure: true
                });
                results.config = configResult;
                console.log("✓ configurationsuccess");
            } catch (error) {
                results.config = { error: `configurationfailed: ${error.message}` };
                console.log("✗ configurationfailed");
            }

            console.log("test...");
            try {
                const pingResult = await ping_test({
                    url: "https://httpbin.org",
                    count: 2
                });
                results.ping = pingResult;
                console.log("✓ Pingtestsuccess");
            } catch (error) {
                results.ping = { error: `Pingtestfailed: ${error.message}` };
                console.log("✗ Pingtestfailed");
            }

            // 3. testGETrequest
            console.log("testGETrequest...");
            try {
                const getResult = await http_get({
                    url: "https://httpbin.org/get",
                    headers: {
                        "User-Agent": "OkHttp-Network-Tester/1.0"
                    }
                });
                results.get = getResult;
                console.log("✓ GETrequestsuccess");

                console.log("\n====== GETrequestresultwant ======");
                console.log(`state: ${getResult.status_code} ${getResult.status_message}`);

                if (getResult.json) {
                    console.log("GETresponsedata:");

                    if (getResult.json.headers) {
                        console.log("- sendrequest:");
                        Object.keys(getResult.json.headers).forEach(key => {
                            console.log(`  ${key}: ${getResult.json.headers[key]}`);
                        });
                    }

                    if (getResult.json.url) {
                        console.log(`- requestURL: ${getResult.json.url}`);
                    }

                    if (getResult.json.origin) {
                        console.log(`- IP: ${getResult.json.origin}`);
                    }
                }
                console.log("===============================\n");
            } catch (error) {
                results.get = { error: `GETrequest failed: ${error.message}` };
                console.log("✗ GETrequest failed");
            }

            // 4. testPOSTrequest
            console.log("testPOSTrequest...");
            try {
                const postResult = await http_post({
                    url: "https://httpbin.org/post",
                    body: {
                        name: "OkHttptest",
                        timestamp: new Date().toISOString()
                    },
                    headers: {
                        "Content-Type": "application/json",
                        "User-Agent": "OkHttp-Network-Tester/1.0"
                    }
                });
                results.post = postResult;
                console.log("✓ POSTrequestsuccess");
            } catch (error) {
                results.post = { error: `POSTrequest failed: ${error.message}` };
                console.log("✗ POSTrequest failed");
            }

            // 5. testPUTrequest
            console.log("testPUTrequest...");
            try {
                const putResult = await http_put({
                    url: "https://httpbin.org/put",
                    body: {
                        name: "OkHttptest",
                        timestamp: new Date().toISOString(),
                        action: "update"
                    },
                    headers: {
                        "Content-Type": "application/json",
                        "User-Agent": "OkHttp-Network-Tester/1.0"
                    }
                });
                results.put = putResult;
                console.log("✓ PUTrequestsuccess");
            } catch (error) {
                results.put = { error: `PUTrequest failed: ${error.message}` };
                console.log("✗ PUTrequest failed");
            }

            // 6. testDELETErequest
            console.log("testDELETErequest...");
            try {
                const deleteResult = await http_delete({
                    url: "https://httpbin.org/delete",
                    headers: {
                        "User-Agent": "OkHttp-Network-Tester/1.0"
                    }
                });
                results.delete = deleteResult;
                console.log("✓ DELETErequestsuccess");
            } catch (error) {
                results.delete = { error: `DELETErequest failed: ${error.message}` };
                console.log("✗ DELETErequest failed");
            }

            return {
                message: "featuretestdone",
                test_results: results,
                timestamp: new Date().toISOString(),
                summary: "testeachtypefeature，includingconfiguration、PingtestandHTTPrequest。eachfeaturetestresult。"
            };
        } catch (error) {
            return {
                success: false,
                message: `testthroughmediumerror: ${error.message}`
            };
        }
    }

    /**
     * @param func originalfunction
     * @param params functionparameters
     * @param successMessage successmessage
     * @param failMessage failedmessage
     */
    async function network_wrap<T>(
        func: (params: any) => Promise<any>,
        params: any,
        successMessage: string,
        failMessage: string,
        additionalInfo: string = ""
    ): Promise<void> {
        try {
            console.log(`startfunction: ${func.name || 'anonymousfunction'}`);
            console.log(`parameters:`, JSON.stringify(params, undefined, 2));

            const result = await func(params);

            console.log(`function ${func.name || 'anonymousfunction'} result:`, JSON.stringify(result, undefined, 2));

            if (result === undefined) return;

            // according toresulttypeprocess
            if (typeof result === "boolean") {
                complete({
                    success: result,
                    message: result ? successMessage : failMessage,
                    additionalInfo: additionalInfo
                });
            } else {
                // datatyperesult
                complete({
                    success: true,
                    message: successMessage,
                    additionalInfo: additionalInfo,
                    data: result
                });
            }
        } catch (error) {
            console.error(`function ${func.name || 'anonymousfunction'} failed!`);
            console.error(`errorinformation: ${error.message}`);
            console.error(`errorheapstack: ${error.stack}`);

            // processerror
            complete({
                success: false,
                message: `${failMessage}: ${error.message}`,
                additionalInfo: additionalInfo,
                error_stack: error.stack
            });
        }
    }

    return {
        config_client: async (params) => await network_wrap(
            config_client,
            params,
            "configurationHTTPsuccess",
            "configurationHTTPfailed"
        ),
        http_get: async (params) => await network_wrap(
            http_get,
            params,
            "GETrequestsuccess",
            "GETrequest failed"
        ),
        http_post: async (params) => await network_wrap(
            http_post,
            params,
            "POSTrequestsuccess",
            "POSTrequest failed"
        ),
        http_put: async (params) => await network_wrap(
            http_put,
            params,
            "PUTrequestsuccess",
            "PUTrequest failed"
        ),
        http_delete: async (params) => await network_wrap(
            http_delete,
            params,
            "DELETErequestsuccess",
            "DELETErequest failed"
        ),
        ping_test: async (params) => await network_wrap(
            ping_test,
            params,
            "testsuccess",
            "testfailed"
        ),
        test_all: async () => await network_wrap(
            test_all,
            {},
            "featuretestdone",
            "featuretestfailed"
        )
    };
})();

exports.config_client = networkTest.config_client;
exports.http_get = networkTest.http_get;
exports.http_post = networkTest.http_post;
exports.http_put = networkTest.http_put;
exports.http_delete = networkTest.http_delete;
exports.ping_test = networkTest.ping_test;
exports.test_all = networkTest.test_all;
exports.main = networkTest.test_all; 