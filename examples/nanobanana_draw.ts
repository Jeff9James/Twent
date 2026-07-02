/* METADATA
{
  "name": "nanobanana_draw",
  "description": {
    "zh": "using Nano Banana API (based onGrsaiapiservice/https://grsai.com/) according tograph，supportgraphandgraphgraph（canimageURLorlocalimagepath；localimagewilluploadtographwithURL），willimagesavetolocal /sdcard/Download/Operit/draws/ directory，back Markdown image。",
    "en": "Generate images using the Nano Banana API (via Grsai service / https://grsai.com/). Supports text-to-image and image-to-image (you can provide reference image URLs or local image paths; local images will be uploaded first to get public URLs). Saves images to /sdcard/Download/Operit/draws/ and returns a Markdown image reference."
  },
  "env": [
    "NANOBANANA_API_KEY",
    "BEEIMG_API_KEY"
  ],
  "tools": [
    {
      "name": "draw_image",
      "description": {
        "zh": "according to Nano Banana API doneimage（supportgraphandgraphgraph），savetolocalback Markdown image。",
        "en": "Generate an image via the Nano Banana API using a prompt (supports text-to-image and image-to-image), save locally, and return a Markdown image reference."
      },
      "parameters": [
        { "name": "prompt", "description": { "zh": "graph（orChinesecan）", "en": "Image prompt (Chinese or English)" }, "type": "string", "required": true },
        { "name": "model", "description": { "zh": "Nano Banana modelname，default nano-banana-pro", "en": "Nano Banana model name (default: nano-banana-pro)" }, "type": "string", "required": false },
        { "name": "aspect_ratio", "description": { "zh": "outputgraph，e.g. '1:1', '16:9', 'auto' etc.，optional", "en": "Output aspect ratio, e.g. '1:1', '16:9', 'auto' (optional)" }, "type": "string", "required": false },
        { "name": "image_size", "description": { "zh": "outputgraphlargesmall，only nano-banana-pro support，e.g. '1K', '2K', '4K'，optional", "en": "Output image size (only supported by nano-banana-pro), e.g. '1K', '2K', '4K' (optional)" }, "type": "string", "required": false },
        { "name": "image_urls", "description": { "zh": "graphURLarray（graphgraph），supportformat：stringarray['https://...'] or JSONstring'[\"https://...\"]' or'url1,url2'，optional", "en": "Reference image URL list for img2img. Accepts: string array ['https://...'], or JSON string '[\"https://...\"]', or comma-separated 'url1,url2' (optional)." }, "type": "array", "required": false },
        { "name": "image_paths", "description": { "zh": "graphlocalpatharray（graphgraph，willuploadgraphagainintodone），supportformat：stringarray['/sdcard/...'] or JSONstring or ，optional", "en": "Reference local image path list for img2img (will be uploaded first). Accepts: string array ['/sdcard/...'], or JSON string, or comma-separated list (optional)." }, "type": "array", "required": false },
        { "name": "file_name", "description": { "zh": "customsavetolocalfile（notpathandextension）", "en": "Custom output file name (without path or extension)" }, "type": "string", "required": false },
        { "name": "poll_interval_ms", "description": { "zh": "between（），default 5000", "en": "Polling interval (milliseconds), default 5000" }, "type": "number", "required": false },
        { "name": "max_wait_time_ms", "description": { "zh": "mostlongwaitwhenbetween（）。default 5 ；when image_size=4K whendefault 15 ", "en": "Max wait time (milliseconds). Default 5 minutes; default 15 minutes when image_size=4K." }, "type": "number", "required": false }
      ]
    }
  ]
}
*/

const nanobananaDraw = (function () {
    const client = OkHttp.newClient();

    const BEEIMG_UPLOAD_ENDPOINT = "https://beeimg.com/api/upload/file/json/";

    // APIconfiguration
    const API_ENDPOINT = "https://grsai.dakka.com.cn/v1/draw/nano-banana";
    const RESULT_ENDPOINT = "https://grsai.dakka.com.cn/v1/draw/result";
    const DEFAULT_MODEL = "nano-banana-pro";
    const DOWNLOAD_ROOT = "/sdcard/Download";
    const OPERIT_DIR = `${DOWNLOAD_ROOT}/Operit`;
    const DRAWS_DIR = `${OPERIT_DIR}/draws`;

    const POLL_INTERVAL = 5000;      // each5next
    const MAX_WAIT_TIME = 300000;    // mostmanywait5

    function isRecord(value: unknown): value is Record<string, unknown> {
        return typeof value === "object" && value !== null;
    }

    function getErrorMessage(error: unknown): string {
        if (error instanceof Error) return error.message;
        return String(error);
    }

    function getErrorStack(error: unknown): string | undefined {
        if (error instanceof Error) return error.stack;
        return undefined;
    }

    function normalizePositiveInt(value: unknown, fallback: number): number {
        if (value === undefined || value === null) {
            return fallback;
        }
        const n = typeof value === "number" ? value : parseInt(String(value), 10);
        if (!Number.isFinite(n) || n <= 0) {
            return fallback;
        }
        return Math.floor(n);
    }

    function getApiKey(): string {
        const apiKey = getEnv("NANOBANANA_API_KEY");
        if (!apiKey) {
            throw new Error("NANOBANANA_API_KEY notconfiguration，inenvironmentvariablesmediumsettings Nano Banana  API Key。");
        }
        return apiKey;
    }

    function getBeeimgApiKey(): string {
        return getEnv("BEEIMG_API_KEY") || "";
    }

    function guessMimeTypeFromPath(filePath: string): string {
        const lower = filePath.toLowerCase();
        if (lower.endsWith(".png")) return "image/png";
        if (lower.endsWith(".jpg") || lower.endsWith(".jpeg")) return "image/jpeg";
        if (lower.endsWith(".webp")) return "image/webp";
        if (lower.endsWith(".gif")) return "image/gif";
        return "application/octet-stream";
    }

    function safeJsonParseLoose(text: string): unknown {
        const trimmed = (text || "").trim();
        if (!trimmed) return null;
        try {
            return JSON.parse(trimmed) as unknown;
        } catch (e) {
            const start = trimmed.indexOf("{");
            const end = trimmed.lastIndexOf("}");
            if (start !== -1 && end !== -1 && end > start) {
                return JSON.parse(trimmed.substring(start, end + 1)) as unknown;
            }
            throw e;
        }
    }

    async function uploadImageToBeeimg(filePath: string): Promise<string> {
        const exists = await Tools.Files.exists(filePath);
        if (!exists.exists) {
            throw new Error(`graphfilenotin: ${filePath}`);
        }

        const apiKey = getBeeimgApiKey();
        if (!apiKey) {
            throw new Error("using image_paths needwantconfiguration BEEIMG_API_KEY（used forlocalimageuploadtographwithURL）。");
        }

        const resp = await Tools.Net.uploadFile({
            url: BEEIMG_UPLOAD_ENDPOINT,
            method: "POST",
            form_data: {
                apikey: apiKey
            },
            files: [
                {
                    field_name: "file",
                    file_path: filePath,
                    content_type: guessMimeTypeFromPath(filePath)
                }
            ]
        });

        if (resp.statusCode < 200 || resp.statusCode >= 300) {
            throw new Error(`BeeIMG uploadfailed: HTTP ${resp.statusCode} - ${resp.content}`);
        }

        let parsed: unknown;
        try {
            parsed = safeJsonParseLoose(resp.content);
        } catch (e: unknown) {
            throw new Error(`BeeIMG uploadresponseparsefailed: ${getErrorMessage(e)}`);
        }

        const files = isRecord(parsed) && isRecord(parsed["files"]) ? (parsed["files"] as Record<string, unknown>) : null;
        const ok = !!files && (files["status"] === "Success" || files["code"] === "200" || files["code"] === 200);
        const url = files ? files["url"] : undefined;
        if (!ok || (typeof url !== "string" && typeof url !== "number") || String(url).trim().length === 0) {
            throw new Error(`BeeIMG uploadfailed: ${resp.content}`);
        }
        return String(url);
    }

    function sanitizeFileName(name: string): string {
        const safe = name.replace(/[\\/:*?"<>|]/g, "_").trim();
        if (!safe) {
            return `nano_draw_${Date.now()}`;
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

    async function ensureDirectories(): Promise<void> {
        const dirs = [DOWNLOAD_ROOT, OPERIT_DIR, DRAWS_DIR];
        for (const dir of dirs) {
            try {
                const result = await Tools.Files.mkdir(dir);
                if (!result.successful) {
                    console.warn(`createdirectoryfailed(cancanalreadyin): ${dir} -> ${result.details}`);
                }
            } catch (e: unknown) {
                console.warn(`createdirectoryexception: ${dir} -> ${getErrorMessage(e)}`);
            }
        }
    }

    async function callNanobananaApi(params: {
        prompt: string;
        model?: string;
        aspect_ratio?: string;
        image_size?: string;
        image_urls?: string[];
        poll_interval_ms?: number;
        max_wait_time_ms?: number;
    }): Promise<string> {
        const apiKey = getApiKey();
        const model = (params.model && params.model.trim().length > 0)
            ? params.model.trim()
            : DEFAULT_MODEL;

        const body: Record<string, unknown> = {
            model: model,
            prompt: params.prompt,
            webHook: "-1",  // offkey：i.e.backtaskID
            shutProgress: false
        };

        // addoptionalparameters
        if (params.aspect_ratio && params.aspect_ratio.trim().length > 0) {
            body.aspectRatio = params.aspect_ratio.trim();
        }

        if (params.image_size && params.image_size.trim().length > 0) {
            body.imageSize = params.image_size.trim();
        }

        // supportformat：['https://example.com/1.jpg', 'https://example.com/2.jpg']
        // or JSONstring："[\"https://...\"]"
        if (params.image_urls && Array.isArray(params.image_urls) && params.image_urls.length > 0) {
            body.urls = params.image_urls.filter(url => url && url.trim().length > 0);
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

        console.log("step1/2: commitgraphtask...");
        const response = await request.build().execute();

        if (!response.isSuccessful()) {
            throw new Error(`Nano Banana API failed: ${response.statusCode} - ${response.content}`);
        }

        let parsed: unknown;
        try {
            parsed = JSON.parse(response.content) as unknown;
        } catch (e: unknown) {
            throw new Error(`parse Nano Banana responsefailed: ${getErrorMessage(e)}`);
        }

        if (!isRecord(parsed) || !isRecord(parsed["data"]) || typeof (parsed["data"] as Record<string, unknown>)["id"] !== "string") {
            throw new Error("APIresponsemediumnottotaskID，checkparametersyesnocorrect。response: " + JSON.stringify(parsed));
        }

        const taskId: string = (parsed["data"] as Record<string, unknown>)["id"] as string;
        console.log(`taskcommitsuccess! ID: ${taskId}`);
        const pollIntervalMs = params.poll_interval_ms ?? POLL_INTERVAL;
        const maxWaitTimeMs = params.max_wait_time_ms ?? MAX_WAIT_TIME;
        console.log(`step2/2: waittaskdone（medium，each${pollIntervalMs / 1000}next，mostlongwait${Math.ceil(maxWaitTimeMs / 60000)}）...`);

        return taskId;
    }

    async function pollForResult(taskId: string, options?: { poll_interval_ms?: number; max_wait_time_ms?: number }): Promise<string> {
        const apiKey = getApiKey();
        const startTime = Date.now();
        let attempts = 0;

        const pollIntervalMs = normalizePositiveInt(options?.poll_interval_ms, POLL_INTERVAL);
        const maxWaitTimeMs = normalizePositiveInt(options?.max_wait_time_ms, MAX_WAIT_TIME);

        const requestBody = JSON.stringify({ id: taskId });
        const headers = {
            "accept": "application/json",
            "content-type": "application/json",
            "Authorization": `Bearer ${apiKey}`
        };

        while (Date.now() - startTime < maxWaitTimeMs) {
            attempts++;
            console.log(`${attempts}nexttaskstate...`);

            const request = client
                .newRequest()
                .url(RESULT_ENDPOINT)
                .method("POST")
                .headers(headers)
                .body(requestBody, "json");

            const response = await request.build().execute();

            if (!response.isSuccessful()) {
                throw new Error(`resultfailed: ${response.statusCode} - ${response.content}`);
            }

            let parsed: unknown;
            try {
                parsed = JSON.parse(response.content) as unknown;
            } catch (e: unknown) {
                throw new Error(`parseresultresponsefailed: ${getErrorMessage(e)}`);
            }

            if (!isRecord(parsed) || parsed["code"] !== 0 || !isRecord(parsed["data"])) {
                console.warn(`responseexception: ${JSON.stringify(parsed)}`);
                await new Promise(resolve => setTimeout(resolve, pollIntervalMs));
                continue;
            }

            const data = parsed["data"] as Record<string, unknown>;
            const progress: number = typeof data["progress"] === "number" ? data["progress"] : 0;
            const status: string = typeof data["status"] === "string" ? data["status"] : "unknown";

            console.log(`currentinto: ${progress}% | state: ${status}`);

            if (status === "succeeded") {
                console.log("✅ taskdone!");
                const results = data["results"];
                const first = Array.isArray(results) && results.length > 0 ? results[0] : null;
                const url = isRecord(first) ? first["url"] : undefined;
                if ((typeof url !== "string" && typeof url !== "number") || String(url).trim().length === 0) {
                    throw new Error("taskdoneresponsemediumnottoimageURL: " + JSON.stringify(data));
                }
                return String(url);
            } else if (status === "failed") {
                const reason: string = typeof data["failure_reason"] === "string" ? data["failure_reason"] : "unknownbecause";
                const error: string = typeof data["error"] === "string" ? data["error"] : "";
                throw new Error(`taskfailed: ${reason} - ${error}`);
            } else if (status === "running" && progress > 0) {
                console.log(`donemedium... into: ${progress}%`);
            }

            await new Promise(resolve => setTimeout(resolve, pollIntervalMs));
        }

        throw new Error(`tasktimeout: waitthrough${Math.ceil(maxWaitTimeMs / 60000)}notdone`);
    }

    function guessExtensionFromUrl(url: string): string {
        const match = url.match(/\.(png|jpg|jpeg|webp|gif)(?:\?|#|$)/i);
        if (match && match[1]) {
            return match[1].toLowerCase();
        }
        return "png";
    }

    interface DrawImageParams {
        prompt: string;
        model?: string;
        aspect_ratio?: string;
        image_size?: string;
        image_urls?: string[] | string;
        image_paths?: string[] | string;
        file_name?: string;
        poll_interval_ms?: number | string;
        max_wait_time_ms?: number | string;
    }

    interface DrawImageResult {
        file_path: string;
        file_uri: string;
        markdown: string;
        prompt: string;
        model: string;
        aspect_ratio?: string;
        image_size?: string;
        image_urls?: string[] | string;
        image_paths?: string[] | string;
        hint: string;
    }

    async function draw_image(params: DrawImageParams): Promise<DrawImageResult> {
        if (!params || !params.prompt || params.prompt.trim().length === 0) {
            throw new Error("parameters prompt notcanfornull。");
        }

        const prompt = params.prompt.trim();

        const pollIntervalMs = normalizePositiveInt(params.poll_interval_ms, POLL_INTERVAL);
        const normalizedImageSize = params.image_size ? params.image_size.trim().toUpperCase() : "";
        const defaultMaxWaitTimeMs = normalizedImageSize === "4K" ? 900000 : MAX_WAIT_TIME;
        const maxWaitTimeMs = normalizePositiveInt(params.max_wait_time_ms, defaultMaxWaitTimeMs);

        function parseImageUrls(image_urls: string[] | string): string[] {
            if (Array.isArray(image_urls)) {
                return image_urls.filter(url => url && url.trim().length > 0);
            }

            if (typeof image_urls === "string") {
                try {
                    const parsed: unknown = JSON.parse(image_urls) as unknown;
                    if (Array.isArray(parsed)) {
                        return parsed.filter((url) => typeof url === "string" && url.trim().length > 0);
                    }
                } catch (e) {
                }

                const splitUrls = image_urls.split(",")
                    .map(url => url.trim())
                    .filter(url => url.length > 0);
                if (splitUrls.length > 0) {
                    return splitUrls;
                }
            }

            return [];
        }

        function parseImagePaths(image_paths: string[] | string): string[] {
            if (Array.isArray(image_paths)) {
                return image_paths.filter(p => p && String(p).trim().length > 0).map(p => String(p).trim());
            }
            if (typeof image_paths === "string") {
                try {
                    const parsed: unknown = JSON.parse(image_paths) as unknown;
                    if (Array.isArray(parsed)) {
                        return parsed.filter((p) => p && String(p).trim().length > 0).map((p) => String(p).trim());
                    }
                } catch (e) {
                    // ignore
                }

                const splitPaths = image_paths.split(",")
                    .map(p => p.trim())
                    .filter(p => p.length > 0);
                if (splitPaths.length > 0) {
                    return splitPaths;
                }
            }
            return [];
        }

        let imageUrlsArray: string[] = [];
        if (params.image_urls) {
            imageUrlsArray = parseImageUrls(params.image_urls);
            if (imageUrlsArray.length === 0) {
                throw new Error("parameters image_urls yesvalidURLarray。");
            }
        }

        let imagePathsArray: string[] = [];
        if (params.image_paths) {
            imagePathsArray = parseImagePaths(params.image_paths);
            if (imagePathsArray.length === 0) {
                throw new Error("parameters image_paths yesvalidlocalpatharray。");
            }
        }

        if (imagePathsArray.length > 0) {
            console.log(`to ${imagePathsArray.length} localgraph，startuploadwithURL...`);
            for (const p of imagePathsArray) {
                const url = await uploadImageToBeeimg(p);
                imageUrlsArray.push(url);
            }
            console.log("localgraphuploaddone。");
        }

        await ensureDirectories();

        const taskId = await callNanobananaApi({
            prompt,
            model: params.model,
            aspect_ratio: params.aspect_ratio,
            image_size: params.image_size,
            image_urls: imageUrlsArray,
            poll_interval_ms: pollIntervalMs,
            max_wait_time_ms: maxWaitTimeMs
        });

        const imageUrl = await pollForResult(taskId, { poll_interval_ms: pollIntervalMs, max_wait_time_ms: maxWaitTimeMs });

        const ext = guessExtensionFromUrl(imageUrl);
        const baseName = buildFileName(prompt, params.file_name ?? null);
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
            aspect_ratio: params.aspect_ratio,
            image_size: params.image_size,
            image_urls: params.image_urls,
            image_paths: params.image_paths,
            hint: hintLines.join("\n")
        };
    }

    async function draw_image_wrapper(params: DrawImageParams) {
        try {
            const result = await draw_image(params);
            complete({
                success: true,
                message: "imagedonesuccess，alreadysaveto /sdcard/Download/Operit/draws/，back Markdown image。",
                data: result
            });
        } catch (error: unknown) {
            console.error("draw_image failed:", error);
            complete({
                success: false,
                message: `imagedonefailed: ${getErrorMessage(error)}`,
                error_stack: getErrorStack(error)
            });
        }
    }

    return {
        draw_image: draw_image_wrapper
    };
})();

exports.draw_image = nanobananaDraw.draw_image;
