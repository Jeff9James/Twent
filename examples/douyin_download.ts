/*
METADATA
{
    "name": "douyin_download",
    "description": { "zh": "tool，fromlinkormediumdownloadnonevideofeature。", "en": "Douyin toolkit for extracting and downloading watermark-free videos from share links or share codes." },
    "enabledByDefault": true,
    "tools": [
        {
            "name": "get_douyin_download_link",
            "description": { "zh": "parselinkor，downloadnonevideotolocal", "en": "Parse a Douyin share link/code and download a watermark-free video to local storage." },
            "parameters": [
                {
                    "name": "input",
                    "description": { "zh": "linkorincludinglinktext", "en": "Douyin share link, or share-code text that contains a link." },
                    "type": "string",
                    "required": true
                }
            ]
        },
        {
            "name": "get_douyin_video_info",
            "description": { "zh": "parselinkor，onlygetvideoinformationandnonedownloadlink，notdownloadvideo", "en": "Parse a Douyin share link/code and return video info + watermark-free download URL (without downloading)." },
            "parameters": [
                {
                    "name": "input",
                    "description": { "zh": "linkorincludinglinktext", "en": "Douyin share link, or share-code text that contains a link." },
                    "type": "string",
                    "required": true
                }
            ]
        }
    ]
}
*/
const douyin = (function () {
    /**
     */
    async function douyin_wrap<T, U>(
        func: (params: T) => Promise<U>,
        params: T,
        successMessage: string,
        failMessage: string
    ): Promise<void> {
        try {
            console.log(`startfunction: ${func.name || 'anonymousfunction'}`);
            const result = await func(params);
            complete({ success: true, message: successMessage, data: result });
        } catch (error: unknown) {
            console.error(`function ${func.name || 'anonymousfunction'} failed! error: ${error instanceof Error ? error.message : String(error)}`);
            complete({ success: false, message: `${failMessage}: ${error instanceof Error ? error.message : String(error)}`, error_stack: error instanceof Error ? error.stack : undefined });
        }
    }

    const client = OkHttp.newClient();

    const DOUYIN_URL_PATTERNS = [
        /https?:\/\/v\.douyin\.com\/[^\s]+/,
        /https?:\/\/www\.douyin\.com\/video\/[0-9]+/,
        /https?:\/\/www\.douyin\.com\/share\/video\/[0-9]+/
    ];

    /**
     */
    function extractDouyinUrl(text: string): string | null {
        for (const pattern of DOUYIN_URL_PATTERNS) {
            const match = text.match(pattern);
            if (match) {
                return match[0];
            }
        }
        return null;
    }

    /**
     */
    async function resolveDouyinUrl(shareUrl: string): Promise<{ videoId: string, downloadUrl: string, videoTitle: string }> {
        try {
            console.log(`currentlyparselink: ${shareUrl}`);

            const request = client.newRequest()
                .url(shareUrl)
                .method('GET')
                .headers({
                    "User-Agent": "Mozilla/5.0 (iPhone; CPU iPhone OS 17_2 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) EdgiOS/121.0.2277.107 Version/17.0 Mobile/15E148 Safari/604.1",
                    "Accept": "text/html,application/xhtml+xml,application/xml;q=0.9,image/webp,*/*;q=0.8",
                    "Accept-Language": "zh-CN,zh;q=0.9,en;q=0.8",
                    "Connection": "keep-alive"
                });

            const response = await request.build().execute();

            if (!response.isSuccessful()) {
                throw new Error(`linkparsefailed (${response.statusCode})`);
            }

            const html = response.content;

            const routerDataMatch = html.match(/window\._ROUTER_DATA\s*=\s*({[\s\S]*?})<\/script>/);
            if (routerDataMatch && routerDataMatch[1]) {
                try {
                    const routerData = JSON.parse(routerDataMatch[1]);
                    // The actual key might vary, let's find it dynamically
                    const pageDataKey = Object.keys(routerData.loaderData).find(k => k.includes('/page'));
                    if (!pageDataKey) {
                        throw new Error("nonein _ROUTER_DATA mediumtodata");
                    }
                    const videoData = routerData.loaderData[pageDataKey]?.videoInfoRes?.item_list?.[0];

                    if (videoData) {
                        const videoId = videoData.aweme_id;
                        const videoTitle = videoData.desc;
                        const watermarkedUrl = videoData.video?.play_addr?.url_list?.[0];

                        if (videoId && videoTitle && watermarkedUrl) {
                            console.log(`via _ROUTER_DATA tovideoinformation: ID=${videoId}`);
                            const downloadUrl = watermarkedUrl.replace("playwm", "play");
                            return { videoId, downloadUrl, videoTitle };
                        }
                    }
                } catch (e: unknown) {
                    console.error(`parse _ROUTER_DATA JSON failed: ${e instanceof Error ? e.message : String(e)}`);
                }
            }

            throw new Error("nonefromHTMLmediumparseout _ROUTER_DATA");

        } catch (error) {
            console.error(`parselinkwhenoutwrong: ${error instanceof Error ? error.message : String(error)}`);
            throw error;
        }
    }

    /**
     */
    async function get_douyin_download_link(params: { input: string }): Promise<string> {
        const { input } = params;

        if (!input) {
            throw new Error("inputcontentnotcanfornull");
        }

        console.log("startgetdownloadnonevideo...");

        try {
            const douyinUrl = extractDouyinUrl(input);
            if (!douyinUrl) {
                throw new Error("nottovalidlink");
            }
            console.log(`tolink: ${douyinUrl}`);

            console.log("currentlyparselink...");
            const { videoId, downloadUrl, videoTitle: rawVideoTitle } = await resolveDouyinUrl(douyinUrl);
            console.log(`parsetovideoID: ${videoId}`);
            console.log(`gettononedownloadlink: ${downloadUrl}`);

            let videoTitle = (rawVideoTitle || `douyin_${videoId}`).trim();
            videoTitle = videoTitle.replace(/[\\/:*?"<>|]/g, '_');

            const baseDir = "/sdcard/Download/OperitScripts";
            const destinationDir = `${baseDir}/douyin`;
            const destinationPath = `${destinationDir}/${videoTitle}_${videoId}.mp4`;

            console.log(`correctdirectoryin: ${destinationDir}`);
            const dirsToCreate = ["/sdcard/Download/", baseDir, destinationDir];
            for (const dir of dirsToCreate) {
                const mkdirResult = await Tools.Files.mkdir(dir);
                if (!mkdirResult.successful) {
                    console.warn(`createdirectory '${dir}' failed (cancanalreadyin): ${mkdirResult.details}`);
                }
            }

            console.log(`startdownloadvideoto: ${destinationPath}`);
            const downloadResult = await Tools.Files.download(downloadUrl, destinationPath);

            if (!downloadResult.successful) {
                throw new Error(`videodownloadfailed: ${downloadResult.details}`);
            }

            const successMessage = `video"${videoTitle}"successdownloadto: ${destinationPath}`;
            console.log(successMessage);
            return successMessage;

        } catch (error) {
            const message = error instanceof Error ? error.message : String(error);
            console.error(`processfailed: ${message}`);
            throw new Error(message);
        }
    }

    /**
     */
    async function get_douyin_video_info(params: { input: string }): Promise<{ videoId: string; videoTitle: string; downloadUrl: string; originalUrl: string }> {
        const { input } = params;

        if (!input) {
            throw new Error("inputcontentnotcanfornull");
        }

        console.log("startparsevideoinformation...");

        try {
            const douyinUrl = extractDouyinUrl(input);
            if (!douyinUrl) {
                throw new Error("nottovalidlink");
            }
            console.log(`tolink: ${douyinUrl}`);

            console.log("currentlyparselink...");
            const { videoId, downloadUrl, videoTitle } = await resolveDouyinUrl(douyinUrl);
            console.log(`parsetovideoID: ${videoId}`);
            console.log(`gettononedownloadlink: ${downloadUrl}`);
            console.log(`videotitle: ${videoTitle}`);

            const result = {
                videoId,
                videoTitle,
                downloadUrl,
                originalUrl: douyinUrl
            };

            console.log("videoinformationparsesuccess");
            return result;

        } catch (error) {
            const message = error instanceof Error ? error.message : String(error);
            console.error(`parsefailed: ${message}`);
            throw new Error(message);
        }
    }

    //region testfunction
    /**
     */
    async function main() {
        console.log("🚀 starttoolfeaturetest...");
        await test_download_link();
        const summary = `downloadtooltestdone！\n` +
            `✅ downloadfeaturealreadytest`;
        console.log(`\n${summary}`);
        return summary;
    }

    /**
     * testdownloadfeature
     */
    async function test_download_link() {
        const testUrl = "3.00 05/24 Z@M.JI TLW:/ insidemelodic dubstep，yourecognizeidentify #  #  # level # hot🔥not # up  https://v.douyin.com/AT8AfEbuP_k/ copythislink，openDou，video！"; // usingtrueactuallytextintotest
        console.log(`1. testvideodownloadfeature (usingtrueactuallytext)`);
        try {
            const result = await get_douyin_download_link({ input: testUrl });
            console.log(`✅ downloadfeaturetestsuccess, result: ${result}`);
            return result;
        } catch (e) {
            const errorMessage = e instanceof Error ? e.message : String(e);
            console.error(`❌ downloadfeaturetestfailed: ${errorMessage}`);
            throw e;
        }
    }
    //endregion

    return {
        get_douyin_download_link: (params: { input: string; }) => douyin_wrap(get_douyin_download_link, params, 'videodownloaddone', 'videodownloadfailed'),
        get_douyin_video_info: (params: { input: string; }) => douyin_wrap(get_douyin_video_info, params, 'videoinformationgetsuccess', 'videoinformationgetfailed'),
        main: (params: Record<string, never>) => douyin_wrap(main, params, 'tooltestdone', 'tooltestfailed'),
        test_download_link: (params: Record<string, never>) => douyin_wrap(test_download_link, params, 'downloadlinkgettestsuccess', 'downloadlinkgettestfailed'),
    };
})();

exports.get_douyin_download_link = douyin.get_douyin_download_link;
exports.get_douyin_video_info = douyin.get_douyin_video_info;
exports.main = douyin.main;
exports.test_download_link = douyin.test_download_link;