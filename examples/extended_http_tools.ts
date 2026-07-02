/* METADATA
{
    "name": "extended_http_tools",
    "description": {
        "zh": " HTTP tool： http_request / multipart_request / manage_cookies（webusing execute_shell + googlesearch）。",
        "en": "Extended HTTP tools: http_request / multipart_request / manage_cookies (for web search use execute_shell + googlesearch)."
    },
    "enabledByDefault": true,
    "tools": [
        {
            "name": "http_request",
            "description": { "zh": "send HTTP request。", "en": "Send an HTTP request." },
            "parameters": [
                { "name": "url", "description": { "zh": "request URL", "en": "Request URL" }, "type": "string", "required": true },
                { "name": "method", "description": { "zh": "requestmethod：GET/POST/PUT/DELETE", "en": "Method: GET/POST/PUT/DELETE" }, "type": "string", "required": true },
                { "name": "headers", "description": { "zh": "optional：headers（JSON objectstring）", "en": "Optional: headers (JSON object string)" }, "type": "string", "required": false },
                { "name": "body", "description": { "zh": "optional：request（string）", "en": "Optional: body (string)" }, "type": "string", "required": false },
                { "name": "body_type", "description": { "zh": "optional：json/form/text/xml", "en": "Optional: json/form/text/xml" }, "type": "string", "required": false }
            ]
        },
        {
            "name": "multipart_request",
            "description": { "zh": "uploadfile（multipart）。", "en": "Upload files (multipart)." },
            "parameters": [
                { "name": "url", "description": { "zh": "request URL", "en": "Request URL" }, "type": "string", "required": true },
                { "name": "method", "description": { "zh": "requestmethod：POST/PUT", "en": "Method: POST/PUT" }, "type": "string", "required": true },
                { "name": "headers", "description": { "zh": "optional：headers（JSON objectstring）", "en": "Optional: headers (JSON object string)" }, "type": "string", "required": false },
                { "name": "form_data", "description": { "zh": "optional：form_data（string）", "en": "Optional: form_data (string)" }, "type": "string", "required": false },
                { "name": "files", "description": { "zh": "optional：files（JSON arraystring）", "en": "Optional: files (JSON array string)" }, "type": "string", "required": false }
            ]
        },
        {
            "name": "manage_cookies",
            "description": { "zh": " Cookies。", "en": "Manage cookies." },
            "parameters": [
                { "name": "action", "description": { "zh": "：get/set/clear", "en": "Action: get/set/clear" }, "type": "string", "required": true },
                { "name": "domain", "description": { "zh": "optional：domain", "en": "Optional: domain" }, "type": "string", "required": false },
                { "name": "cookies", "description": { "zh": "optional：cookies（string）", "en": "Optional: cookies (string)" }, "type": "string", "required": false }
            ]
        }
    ]
}
*/

const ExtendedHttpTools = (function () {

    const MAX_INLINE_HTTP_RESPONSE_CHARS = 12_000;

    interface ToolResponse {
        success: boolean;
        message: string;
        data?: any;
    }

    async function http_request(params: { url: string; method: string; headers?: string; body?: string; body_type?: string }): Promise<ToolResponse> {
        const toolParams: ToolParams = {
            url: params.url,
            method: params.method,
        };
        if (params.headers !== undefined) toolParams.headers = params.headers;
        if (params.body !== undefined) toolParams.body = params.body;
        if (params.body_type !== undefined) toolParams.body_type = params.body_type;

        const result = await toolCall({ name: "http_request", params: toolParams });
        const success = result.statusCode >= 200 && result.statusCode < 400;

        const contentStr = typeof result?.content === "string" ? result.content : "";
        if (contentStr.length > MAX_INLINE_HTTP_RESPONSE_CHARS) {
            await Tools.Files.mkdir(OPERIT_CLEAN_ON_EXIT_DIR, true);

            const timestamp = new Date().toISOString().replace(/[:.]/g, "-");
            const rand = Math.floor(Math.random() * 1_000_000);

            let ext = "txt";
            const ct = typeof result?.contentType === "string" ? result.contentType.toLowerCase() : "";
            if (ct.includes("json")) ext = "json";
            else if (ct.includes("html")) ext = "html";
            else if (ct.includes("xml")) ext = "xml";

            const filePath = `${OPERIT_CLEAN_ON_EXIT_DIR}/http_response_${timestamp}_${rand}.${ext}`;
            await Tools.Files.write(filePath, contentStr, false);

            const resultMeta = {
                url: result?.url,
                statusCode: result?.statusCode,
                statusMessage: result?.statusMessage,
                headers: result?.headers,
                contentType: result?.contentType,
                size: result?.size,
                content: "(saved_to_file)",
            };

            return {
                success,
                message: `HTTP requestdone；responsecontentthroughlarge，alreadysavetofile：${filePath}。using read_file_part ，or grep_code inthisfilemediumoffkey。`,
                data: {
                    result: resultMeta,
                    content_saved_to: filePath,
                    operit_clean_on_exit_dir: OPERIT_CLEAN_ON_EXIT_DIR,
                },
            };
        }

        return { success, message: 'HTTP requestdone', data: result };
    }

    async function multipart_request(params: { url: string; method: string; headers?: string; form_data?: string; files?: string }): Promise<ToolResponse> {
        const toolParams: ToolParams = {
            url: params.url,
            method: params.method,
        };
        if (params.headers !== undefined) toolParams.headers = params.headers;
        if (params.form_data !== undefined) toolParams.form_data = params.form_data;
        if (params.files !== undefined) toolParams.files = params.files;

        const result = await toolCall({ name: "multipart_request", params: toolParams });
        const success = result.statusCode >= 200 && result.statusCode < 400;
        return { success, message: 'fileuploaddone', data: result };
    }

    async function manage_cookies(params: { action: string; domain?: string; cookies?: string }): Promise<ToolResponse> {
        const toolParams: ToolParams = {
            action: params.action,
        };
        if (params.domain !== undefined) toolParams.domain = params.domain;
        if (params.cookies !== undefined) toolParams.cookies = params.cookies;

        const result = await toolCall({ name: "manage_cookies", params: toolParams });
        const success = result.statusCode >= 200 && result.statusCode < 400;
        return { success, message: 'Cookies done', data: result };
    }

    async function wrapToolExecution<P>(func: (params: P) => Promise<ToolResponse>, params: P) {
        try {
            const result = await func(params);
            complete(result);
        } catch (error: any) {
            console.error(`Tool ${func.name} failed unexpectedly`, error);
            complete({
                success: false,
                message: `toolwhenoutererror: ${error.message}`,
            });
        }
    }

    async function main() {
        const results: any[] = [];

        results.push({ tool: 'http_request', result: { success: null, message: 'untested（willpairouterstartrequest）' } });
        results.push({ tool: 'multipart_request', result: { success: null, message: 'untested（willuploadfile/pairouterstartrequest）' } });
        results.push({ tool: 'manage_cookies', result: { success: null, message: 'untested（will cookies）' } });

        complete({
            success: true,
            message: " HTTP tooldone（notrequesttest）",
            data: { results }
        });
    }

    return {
        http_request: (params: { url: string; method: string; headers?: string; body?: string; body_type?: string }) => wrapToolExecution(http_request, params),
        multipart_request: (params: { url: string; method: string; headers?: string; form_data?: string; files?: string }) => wrapToolExecution(multipart_request, params),
        manage_cookies: (params: { action: string; domain?: string; cookies?: string }) => wrapToolExecution(manage_cookies, params),
        main,
    };
})();

exports.http_request = ExtendedHttpTools.http_request;
exports.multipart_request = ExtendedHttpTools.multipart_request;
exports.manage_cookies = ExtendedHttpTools.manage_cookies;
exports.main = ExtendedHttpTools.main;
