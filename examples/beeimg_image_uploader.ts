/* METADATA
{
    "name": "beeimg_image_uploader_v2",
    "description": {
        "zh": "BeeIMG（https://beeimg.com/）toolwilllocalimageuploadtographbackimageurl，imagedonetoolactuallynowgraphgraph（graphgraphon）。",
        "en": "Upload a local image to BeeIMG (https://beeimg.com/) and return a public image URL. Useful for image-to-image workflows (make sure img2img is enabled)."
    },
    "env": [
        "BEEIMG_API_KEY"
    ],
    "tools": [
        {
            "name": "upload_image",
            "description": {
                "zh": "using multipart uploadwilllocalimageuploadto BeeIMG graphbackimage url。",
                "en": "Upload a local image to BeeIMG via multipart upload and return the image URL."
            },
            "parameters": [
                { "name": "file_path", "description": { "zh": "wantuploadimagefilepairpath (suggestedusing /sdcard/ oncompletepath)。", "en": "Absolute path of the image file to upload (recommended: full path starting with /sdcard/)." }, "type": "string", "required": true },
                { "name": "album_id", "description": { "zh": "ID (optional)。", "en": "Album ID (optional)." }, "type": "string", "required": false },
                { "name": "privacy", "description": { "zh": "settings，'public' or 'private' (optional)。", "en": "Privacy setting: 'public' or 'private' (optional)." }, "type": "string", "required": false }
            ]
        }
    ]
}
*/

const beeimgUploader = (function () {
    // APIconfiguration
    const API_ENDPOINT = "https://beeimg.com/api/upload/file/json/";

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

    function getApiKey(): string {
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

    interface UploadImageParams {
        file_path: string;
        album_id?: string;
        privacy?: string;
    }

    interface UploadImageResult {
        url: string;
        thumbnail_url?: string;
        page_url?: string;
        details: string;
    }

    async function upload_image(params: UploadImageParams): Promise<UploadImageResult> {
        const file_path = params?.file_path;
        const album_id = params?.album_id;
        const privacy = params?.privacy;

        if (!file_path || String(file_path).trim().length === 0) {
            throw new Error("parameters file_path notcanfornull。");
        }

        const fileExists = await Tools.Files.exists(file_path);
        if (!fileExists.exists) {
            throw new Error(`filenotto: ${file_path} (using /sdcard/ onpairpath)`);
        }

        const apiKey = getApiKey();
        if (!apiKey) {
            throw new Error("BEEIMG_API_KEY notconfiguration，inenvironmentvariablesmediumsettings BeeIMG  API Key。");
        }

        const form_data: Record<string, string> = {
            apikey: apiKey
        };
        if (album_id) form_data.albumid = String(album_id);
        if (privacy) form_data.privacy = String(privacy);

        console.log("currentlyupload...");

        const resp = await Tools.Net.uploadFile({
            url: API_ENDPOINT,
            method: "POST",
            headers: {
                "User-Agent": "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/114.0.0.0 Mobile Safari/537.36"
            },
            form_data,
            files: [
                {
                    field_name: "file",
                    file_path: file_path,
                    content_type: guessMimeTypeFromPath(file_path)
                }
            ]
        });

        if (resp.statusCode < 200 || resp.statusCode >= 300) {
            throw new Error(`uploadrequest failed (HTTP ${resp.statusCode})。cancanyesissueor IP by。\nresponse: ${resp.content}`);
        }

        const responseText = (resp.content || "").trim();
        if (!responseText) {
            throw new Error("uploadfailed：servicebacknullcontent。checkoroff VPN。");
        }

        let jsonResponse: unknown;
        try {
            jsonResponse = safeJsonParseLoose(responseText);
        } catch (e: unknown) {
            throw new Error(`API responseparsefailed。servicebackcontentnotyes JSON:\n${responseText.substring(0, 200)}...`);
        }

        const files = isRecord(jsonResponse) && isRecord(jsonResponse["files"]) ? (jsonResponse["files"] as Record<string, unknown>) : null;
        const ok = !!files && (files["status"] === "Success" || files["code"] === "200" || files["code"] === 200);
        const url = files ? files["url"] : undefined;

        if (ok && (typeof url === "string" || typeof url === "number") && String(url).trim().length > 0) {
            return {
                url: String(url),
                thumbnail_url: files && files["thumbnail_url"] ? String(files["thumbnail_url"]) : undefined,
                page_url: files && files["view_url"] ? String(files["view_url"]) : undefined,
                details: `uploadsuccess! URL: ${String(url)}`
            };
        } else {
            const errMsg = files
                ? (files["status"] || files["message"] || JSON.stringify(files))
                : "unknownerror";
            throw new Error(`BeeIMG API wrong: ${errMsg}`);
        }
    }

    async function wrap<TParams, TResult>(func: (params: TParams) => Promise<TResult>, params: TParams) {
        try {
            const result = await func(params);
            complete({ success: true, message: "imageuploadsuccess", data: result });
        }
        catch (error: unknown) {
            console.error(`Error: ${getErrorMessage(error)}`);
            complete({ success: false, message: getErrorMessage(error), error_stack: getErrorStack(error) });
        }
    }

    return {
        upload_image: (p: UploadImageParams) => wrap(upload_image, p)
    };
})();

exports.upload_image = beeimgUploader.upload_image;
