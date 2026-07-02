/* METADATA
{
  "name": "openai_draw",
  "description": {
    "zh": "using OpenAI formatgraphdone API (/v1/images/generations) according tograph，willimagesavetolocal /sdcard/Download/Operit/draws/ directory，back Markdown image。",
    "en": "Generate images via an OpenAI-compatible image generation API (/v1/images/generations) from a prompt, save to /sdcard/Download/Operit/draws/, and return a Markdown image reference."
  },
  "env": [
    {
      "name": "OPENAI_API_KEY",
      "description": {
        "zh": "OpenAI API Key（required）",
        "en": "OpenAI API key (required)"
      },
      "required": true
    },
    {
      "name": "OPENAI_API_BASE_URL",
      "description": {
        "zh": "OpenAI API Base URL（optional，notdefault https://api.openai.com ）",
        "en": "OpenAI API base URL (optional; defaults to https://api.openai.com)"
      },
      "required": false
    },
    {
      "name": "OPENAI_IMAGE_MODEL",
      "description": {
        "zh": "defaultgraphmodel（optional；when draw_image not model whenusing）",
        "en": "Default image model (optional; used when draw_image doesn't pass model)"
      },
      "required": false
    }
  ],
  "tools": [
    {
      "name": "draw_image",
      "description": {
        "zh": "according to OpenAI formatgraphdoneinterfacedoneimage，savetolocalback Markdown image。",
        "en": "Generate an image via an OpenAI-compatible image generation endpoint using a prompt, save it locally, and return a Markdown image reference."
      },
      "parameters": [
        { "name": "prompt", "description": { "zh": "graph（orChinesecan）", "en": "Prompt for image generation (Chinese or English)" }, "type": "string", "required": true },
        { "name": "model", "description": { "zh": "modelname（optional；notusingenvironmentvariables OPENAI_IMAGE_MODEL，againnotusingdefaultvalue）", "en": "Model name (optional; falls back to env OPENAI_IMAGE_MODEL, then default)" }, "type": "string", "required": false },
        { "name": "size", "description": { "zh": "image，e.g. '1024x1024'，optional", "en": "Image size, e.g. '1024x1024' (optional)" }, "type": "string", "required": false },
        { "name": "file_name", "description": { "zh": "customsavetolocalfile（notpathandextension）", "en": "Custom output file name (without path or extension)" }, "type": "string", "required": false },
        { "name": "api_base_url", "description": { "zh": "OpenAI API Base URL（notenvironmentvariables OPENAI_API_BASE_URL ordefault https://api.openai.com ）", "en": "OpenAI API base URL (optional; falls back to env OPENAI_API_BASE_URL or https://api.openai.com)" }, "type": "string", "required": false }
      ]
    }
  ]
}
*/

/// <reference path="./types/index.d.ts" />

const openaiDraw = (function () {
    const client = OkHttp.newClient();
    const DEFAULT_API_BASE_URL = "https://api.openai.com";
    const DEFAULT_MODEL = "gpt-image-1";

    const DOWNLOAD_ROOT = "/sdcard/Download";
    const OPERIT_DIR = `${DOWNLOAD_ROOT}/Operit`;
    const DRAWS_DIR = `${OPERIT_DIR}/draws`;

    function getApiKey(): string {
        const apiKey = getEnv("OPENAI_API_KEY");
        if (!apiKey) {
            throw new Error("OPENAI_API_KEY notconfiguration，inenvironmentvariablesmediumsettings OpenAI  API Key。");
        }
        return apiKey;
    }

    function joinUrl(baseUrl: string, path: string): string {
        const normalizedBase = baseUrl.endsWith('/') ? baseUrl : `${baseUrl}/`;
        const normalizedPath = path.startsWith('/') ? path.slice(1) : path;
        return `${normalizedBase}${normalizedPath}`;
    }

    function getApiBaseUrl(customBaseUrl?: string | null): string {
        const fromParam = (customBaseUrl || "").trim();
        if (fromParam) return fromParam;

        const fromEnv = (getEnv("OPENAI_API_BASE_URL") || "").trim();
        if (fromEnv) return fromEnv;

        return DEFAULT_API_BASE_URL;
    }

    function getImageEndpoint(baseUrl: string): string {
        const trimmed = baseUrl.trim();
        if (!trimmed) return joinUrl(DEFAULT_API_BASE_URL, "v1/images/generations");

        if (trimmed.includes("/v1/images/generations")) return trimmed;

        // If user passes .../v1, we should append images/generations
        if (trimmed.endsWith("/v1")) return joinUrl(trimmed, "images/generations");
        if (trimmed.endsWith("/v1/")) return joinUrl(trimmed, "images/generations");

        // Otherwise append v1/images/generations
        return joinUrl(trimmed, "v1/images/generations");
    }

    function sanitizeFileName(name: string): string {
        const safe = name.replace(/[\\/:*?"<>|]/g, "_").trim();
        if (!safe) {
            return `openai_draw_${Date.now()}`;
        }
        return safe.substring(0, 80);
    }

    function buildFileName(prompt: string, customName?: string | null): string {
        if (customName && customName.trim().length > 0) {
            return sanitizeFileName(customName);
        }
        const shortPrompt = prompt.length > 40 ? `${prompt.substring(0, 40)}...` : prompt;
        const base = sanitizeFileName(shortPrompt || "image");
        const timestamp = Date.now();
        return `${base}_${timestamp}`;
    }

    async function ensureDirectories() {
        const dirs = [DOWNLOAD_ROOT, OPERIT_DIR, DRAWS_DIR];
        for (const dir of dirs) {
            try {
                const result = await Tools.Files.mkdir(dir);
                if (!result.successful) {
                    console.warn(`createdirectoryfailed(cancanalreadyin): ${dir} -> ${result.details}`);
                }
            } catch (e: any) {
                console.warn(`createdirectoryexception: ${dir} -> ${e?.message || e}`);
            }
        }
    }

    function normalizeBase64(base64: string): string {
        const raw = String(base64 || "").trim();
        if (!raw) return raw;

        // Some providers may return: data:image/png;base64,xxxx
        const prefixIndex = raw.indexOf("base64,");
        if (raw.startsWith("data:") && prefixIndex >= 0) {
            return raw.substring(prefixIndex + "base64,".length).trim();
        }

        return raw;
    }

    type OpenAIImageApiResult = {
        b64_json: string;
        revised_prompt?: string;
        effective_model: string;
    };

    async function callOpenAIImageApi(params: {
        prompt: string;
        model?: string;
        size?: string;
        api_base_url?: string;
    }): Promise<OpenAIImageApiResult> {
        const apiKey = getApiKey();
        const apiBaseUrl = getApiBaseUrl(params.api_base_url);
        const endpoint = getImageEndpoint(apiBaseUrl);

        const modelFromParam = (params.model || "").trim();
        const modelFromEnv = (getEnv("OPENAI_IMAGE_MODEL") || "").trim();
        const effectiveModel = modelFromParam || modelFromEnv || DEFAULT_MODEL;

        const body: any = {
            model: effectiveModel,
            prompt: params.prompt,
            response_format: "b64_json"
        };

        if (params.size && params.size.trim().length > 0) {
            body.size = params.size.trim();
        }

        const headers = {
            "accept": "application/json",
            "content-type": "application/json",
            "Authorization": `Bearer ${apiKey}`
        };

        const request = client
            .newRequest()
            .url(endpoint)
            .method("POST")
            .headers(headers)
            .body(JSON.stringify(body), "json");

        const response = await request.build().execute();

        if (!response.isSuccessful()) {
            throw new Error(`OpenAI image API failed: ${response.statusCode} - ${response.content}`);
        }

        let parsed: any;
        try {
            parsed = JSON.parse(response.content);
        } catch (e: any) {
            throw new Error(`parse OpenAI responsefailed: ${e?.message || e}`);
        }

        const item = parsed?.data?.[0];
        if (!item) {
            throw new Error("OpenAI responsemediumnotto data[0]，checkinterfacebackformat。");
        }

        if (item.b64_json && String(item.b64_json).trim().length > 0) {
            return {
                b64_json: String(item.b64_json),
                revised_prompt: item.revised_prompt ? String(item.revised_prompt) : undefined,
                effective_model: effectiveModel
            };
        }

        if (item.url && String(item.url).trim().length > 0) {
            // Some OpenAI-compatible APIs may return url only. We download it, then read as base64.
            const tmpName = `openai_tmp_${Date.now()}`;
            const tmpPath = `${DRAWS_DIR}/${tmpName}.png`;
            const downloadResult = await Tools.Files.download(String(item.url), tmpPath);
            if (!downloadResult.successful) {
                throw new Error(`downloadimagefailed: ${downloadResult.details}`);
            }

            const readBinary = await Tools.Files.readBinary(tmpPath);
            const contentBase64 = (readBinary as any)?.contentBase64;
            if (!contentBase64 || String(contentBase64).trim().length === 0) {
                throw new Error("downloadimagefailed: contentBase64 fornull");
            }

            try {
                await Tools.Files.deleteFile(tmpPath);
            } catch {
                // ignore
            }

            return {
                b64_json: String(contentBase64),
                revised_prompt: item.revised_prompt ? String(item.revised_prompt) : undefined,
                effective_model: effectiveModel
            };
        }

        throw new Error("OpenAI responsemediumnotto b64_json or url，checkmodel/parameterswithandinterface。");
    }

    async function draw_image(params: {
        prompt: string;
        model?: string;
        size?: string;
        file_name?: string;
        api_base_url?: string;
    }) {
        if (!params || !params.prompt || params.prompt.trim().length === 0) {
            throw new Error("parameters prompt notcanfornull。");
        }

        const prompt = params.prompt.trim();

        await ensureDirectories();

        const apiResult = await callOpenAIImageApi({
            prompt,
            model: params.model,
            size: params.size,
            api_base_url: params.api_base_url
        });

        const baseName = buildFileName(prompt, params.file_name);
        const filePath = `${DRAWS_DIR}/${baseName}.png`;

        const writeResult = await Tools.Files.writeBinary(filePath, normalizeBase64(apiResult.b64_json));
        if (!writeResult.successful) {
            throw new Error(`saveimagefailed: ${writeResult.details}`);
        }

        const fileUri = `file://${filePath}`;
        const markdown = `![AIdoneimage](${fileUri})`;

        const hintLines: string[] = [];
        hintLines.push("imagealreadydonesaveinlocal /sdcard/Download/Operit/draws/ directory。");
        hintLines.push(`localpath: ${filePath}`);
        hintLines.push("");
        hintLines.push("inbacktimemedium，outputdown Markdown image：");
        hintLines.push("");
        hintLines.push(markdown);

        return {
            file_path: filePath,
            file_uri: fileUri,
            markdown,
            prompt,
            revised_prompt: apiResult.revised_prompt || null,
            model: apiResult.effective_model,
            hint: hintLines.join("\n")
        };
    }

    async function draw_image_wrapper(params: {
        prompt: string;
        model?: string;
        size?: string;
        file_name?: string;
        api_base_url?: string;
    }) {
        try {
            const result = await draw_image(params);
            complete({
                success: true,
                message: "imagedonesuccess，alreadysaveto /sdcard/Download/Operit/draws/，back Markdown image。",
                data: result
            });
        } catch (error: any) {
            console.error("draw_image failed:", error);
            complete({
                success: false,
                message: `imagedonefailed: ${error?.message || error}`,
                error_stack: error?.stack
            });
        }
    }

    return {
        draw_image: draw_image_wrapper
    };
})();

exports.draw_image = openaiDraw.draw_image;
