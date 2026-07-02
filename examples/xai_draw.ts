
/* METADATA
{
  "name": "xai_draw",
  "description": {
    "zh": "using xAI graphdone API (grok-2-image-1212) according tograph，willimagesavetolocal /sdcard/Download/Operit/draws/ directory，back Markdown image。",
    "en": "Generate images with the xAI image generation API (grok-2-image-1212) from a prompt, save to /sdcard/Download/Operit/draws/, and return a Markdown image reference."
  },
  "env": [
    "XAI_API_KEY"
  ],
  "tools": [
    {
      "name": "draw_image",
      "description": {
        "zh": "according to xAI graphdone API doneimage，savetolocalback Markdown image。",
        "en": "Generate an image via the xAI image generation API using a prompt, save it locally, and return a Markdown image reference."
      },
      "parameters": [
        { "name": "prompt", "description": { "zh": "graph（orChinesecan）", "en": "Prompt for image generation (Chinese or English)" }, "type": "string", "required": true },
        { "name": "model", "description": { "zh": "xAI graphmodelname，default grok-2-image-1212", "en": "xAI image model name (default: grok-2-image-1212)" }, "type": "string", "required": false },
        { "name": "size", "description": { "zh": "image，e.g. '1024x1024'，optional", "en": "Image size, e.g. '1024x1024' (optional)" }, "type": "string", "required": false },
        { "name": "file_name", "description": { "zh": "customsavetolocalfile（notpathandextension）", "en": "Custom output file name (without path or extension)" }, "type": "string", "required": false }
      ]
    }
  ]
}
*/

const xaiDraw = (function () {
    const client = OkHttp.newClient();
    const API_ENDPOINT = "https://api.x.ai/v1/images/generations";
    const DEFAULT_MODEL = "grok-2-image-1212";

    const DOWNLOAD_ROOT = "/sdcard/Download";
    const OPERIT_DIR = `${DOWNLOAD_ROOT}/Operit`;
    const DRAWS_DIR = `${OPERIT_DIR}/draws`;

    function getApiKey(): string {
        const apiKey = getEnv("XAI_API_KEY");
        if (!apiKey) {
            throw new Error("XAI_API_KEY notconfiguration，inenvironmentvariablesmediumsettings x.ai  API Key。");
        }
        return apiKey;
    }

    function sanitizeFileName(name: string): string {
        const safe = name.replace(/[\\/:*?"<>|]/g, "_").trim();
        if (!safe) {
            return `xai_draw_${Date.now()}`;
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

    async function callXaiImageApi(params: { prompt: string; model?: string; size?: string; }): Promise<string> {
        const apiKey = getApiKey();
        const model = (params.model && params.model.trim().length > 0) ? params.model.trim() : DEFAULT_MODEL;

        const body: any = {
            model,
            prompt: params.prompt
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
            .url(API_ENDPOINT)
            .method("POST")
            .headers(headers)
            .body(JSON.stringify(body), "json");

        const response = await request.build().execute();

        if (!response.isSuccessful()) {
            throw new Error(`xAI image API failed: ${response.statusCode} - ${response.content}`);
        }

        let parsed: any;
        try {
            parsed = JSON.parse(response.content);
        } catch (e: any) {
            throw new Error(`parse xAI responsefailed: ${e?.message || e}`);
        }

        if (!parsed || !parsed.data || !parsed.data[0] || !parsed.data[0].url) {
            throw new Error("xAI responsemediumnottoimage URL，checkmodelandparametersyesnocorrect。");
        }

        return String(parsed.data[0].url);
    }

    function guessExtensionFromUrl(url: string): string {
        const match = url.match(/\.(png|jpg|jpeg|webp|gif)(?:\?|#|$)/i);
        if (match && match[1]) {
            return match[1].toLowerCase();
        }
        return "png";
    }

    async function draw_image(params: { prompt: string; model?: string; size?: string; file_name?: string; }) {
        if (!params || !params.prompt || params.prompt.trim().length === 0) {
            throw new Error("parameters prompt notcanfornull。");
        }

        const prompt = params.prompt.trim();

        await ensureDirectories();

        const imageUrl = await callXaiImageApi({
            prompt,
            model: params.model,
            size: params.size
        });

        const ext = guessExtensionFromUrl(imageUrl);
        const baseName = buildFileName(prompt, params.file_name);
        const filePath = `${DRAWS_DIR}/${baseName}.${ext}`;

        const downloadResult = await Tools.Files.download(imageUrl, filePath);
        if (!downloadResult.successful) {
            throw new Error(`downloadimagefailed: ${downloadResult.details}`);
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
            model: params.model || DEFAULT_MODEL,
            hint: hintLines.join("\n")
        };
    }

    async function draw_image_wrapper(params: { prompt: string; model?: string; size?: string; file_name?: string; }) {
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

exports.draw_image = xaiDraw.draw_image;
