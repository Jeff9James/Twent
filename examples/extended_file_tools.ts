/* METADATA
{
    "name": "extended_file_tools",
    "description": {
        "zh": "filetool： file_exists / move_file / copy_file / file_info / unzip_files / zip_files / open_file / share_file（defaultfiletoolmediumalreadyitem）。",
        "en": "Extended file tools: file_exists / move_file / copy_file / file_info / unzip_files / zip_files / open_file / share_file (removed from default file tools)."
    },
    "enabledByDefault": true,
    "tools": [
        {
            "name": "file_exists",
            "description": { "zh": "checkfileordirectoryyesnoin。", "en": "Check if a file or directory exists." },
            "parameters": [
                { "name": "path", "description": { "zh": "path", "en": "Target path" }, "type": "string", "required": true },
                { "name": "environment", "description": { "zh": "optional：android/linux", "en": "Optional: android/linux" }, "type": "string", "required": false }
            ]
        },
        {
            "name": "move_file",
            "description": { "zh": "orfile/directory。", "en": "Move or rename a file/directory." },
            "parameters": [
                { "name": "source", "description": { "zh": "path", "en": "Source path" }, "type": "string", "required": true },
                { "name": "destination", "description": { "zh": "path", "en": "Destination path" }, "type": "string", "required": true },
                { "name": "environment", "description": { "zh": "optional：android/linux", "en": "Optional: android/linux" }, "type": "string", "required": false }
            ]
        },
        {
            "name": "copy_file",
            "description": { "zh": "copyfile/directory（supportenvironmentcopy）。", "en": "Copy a file/directory (supports cross-environment copy)." },
            "parameters": [
                { "name": "source", "description": { "zh": "path", "en": "Source path" }, "type": "string", "required": true },
                { "name": "destination", "description": { "zh": "path", "en": "Destination path" }, "type": "string", "required": true },
                { "name": "recursive", "description": { "zh": "optional：yesno，default false", "en": "Optional: recursive (default: false)" }, "type": "boolean", "required": false },
                { "name": "source_environment", "description": { "zh": "optional：environment android/linux", "en": "Optional: source environment android/linux" }, "type": "string", "required": false },
                { "name": "dest_environment", "description": { "zh": "optional：environment android/linux", "en": "Optional: destination environment android/linux" }, "type": "string", "required": false }
            ]
        },
        {
            "name": "file_info",
            "description": { "zh": "getfile/directoryinformation。", "en": "Get file/directory info." },
            "parameters": [
                { "name": "path", "description": { "zh": "path", "en": "Target path" }, "type": "string", "required": true },
                { "name": "environment", "description": { "zh": "optional：android/linux", "en": "Optional: android/linux" }, "type": "string", "required": false }
            ]
        },
        {
            "name": "zip_files",
            "description": { "zh": "compressfile/directory。", "en": "Zip files/directories." },
            "parameters": [
                { "name": "source", "description": { "zh": "path", "en": "Source path" }, "type": "string", "required": true },
                { "name": "destination", "description": { "zh": "output zip file path", "en": "Destination zip path" }, "type": "string", "required": true },
                { "name": "environment", "description": { "zh": "optional：android/linux", "en": "Optional: android/linux" }, "type": "string", "required": false }
            ]
        },
        {
            "name": "unzip_files",
            "description": { "zh": "decompress zip file。", "en": "Unzip an archive." },
            "parameters": [
                { "name": "source", "description": { "zh": "zip file path", "en": "Zip file path" }, "type": "string", "required": true },
                { "name": "destination", "description": { "zh": "decompressdirectory", "en": "Destination directory" }, "type": "string", "required": true },
                { "name": "environment", "description": { "zh": "optional：android/linux", "en": "Optional: android/linux" }, "type": "string", "required": false }
            ]
        },
        {
            "name": "open_file",
            "description": { "zh": "systemdefaultappopenfile。", "en": "Open a file with system default app." },
            "parameters": [
                { "name": "path", "description": { "zh": "file path", "en": "File path" }, "type": "string", "required": true },
                { "name": "environment", "description": { "zh": "optional：android/linux", "en": "Optional: android/linux" }, "type": "string", "required": false }
            ]
        },
        {
            "name": "share_file",
            "description": { "zh": "fileotherapp。", "en": "Share a file with other apps." },
            "parameters": [
                { "name": "path", "description": { "zh": "file path", "en": "File path" }, "type": "string", "required": true },
                { "name": "title", "description": { "zh": "optional：title", "en": "Optional: share title" }, "type": "string", "required": false },
                { "name": "environment", "description": { "zh": "optional：android/linux", "en": "Optional: android/linux" }, "type": "string", "required": false }
            ]
        }
    ]
}
*/

const ExtendedFileTools = (function () {

    interface ToolResponse {
        success: boolean;
        message: string;
        data?: any;
    }

    type FileEnvironment = 'android' | 'linux';

    async function file_exists(params: { path: string; environment?: FileEnvironment }): Promise<ToolResponse> {
        const result = await Tools.Files.exists(params.path, params.environment);
        return { success: !!result && (result.exists ?? true), message: 'checkdone', data: result };
    }

    async function move_file(params: { source: string; destination: string; environment?: FileEnvironment }): Promise<ToolResponse> {
        const result = await Tools.Files.move(params.source, params.destination, params.environment);
        return { success: !!result, message: 'done', data: result };
    }

    async function copy_file(params: { source: string; destination: string; recursive?: boolean; source_environment?: FileEnvironment; dest_environment?: FileEnvironment }): Promise<ToolResponse> {
        const result = await Tools.Files.copy(params.source, params.destination, params.recursive, params.source_environment, params.dest_environment);
        return { success: !!result, message: 'copydone', data: result };
    }

    async function file_info(params: { path: string; environment?: FileEnvironment }): Promise<ToolResponse> {
        const result = await Tools.Files.info(params.path, params.environment);
        return { success: !!result, message: 'getinformationdone', data: result };
    }

    async function zip_files(params: { source: string; destination: string; environment?: FileEnvironment }): Promise<ToolResponse> {
        const result = await Tools.Files.zip(params.source, params.destination, params.environment);
        return { success: !!result, message: 'compressdone', data: result };
    }

    async function unzip_files(params: { source: string; destination: string; environment?: FileEnvironment }): Promise<ToolResponse> {
        const result = await Tools.Files.unzip(params.source, params.destination, params.environment);
        return { success: !!result, message: 'decompressdone', data: result };
    }

    async function open_file(params: { path: string; environment?: FileEnvironment }): Promise<ToolResponse> {
        const result = await Tools.Files.open(params.path, params.environment);
        return { success: !!result, message: 'openfiledone', data: result };
    }

    async function share_file(params: { path: string; title?: string; environment?: FileEnvironment }): Promise<ToolResponse> {
        const result = await Tools.Files.share(params.path, params.title, params.environment);
        return { success: !!result, message: 'filedone', data: result };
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
        results.push({ tool: 'file_exists', result: { success: null, message: 'untested' } });
        results.push({ tool: 'move_file', result: { success: null, message: 'untested（will/file）' } });
        results.push({ tool: 'copy_file', result: { success: null, message: 'untested（willcopyfile）' } });
        results.push({ tool: 'file_info', result: { success: null, message: 'untested' } });
        results.push({ tool: 'zip_files', result: { success: null, message: 'untested（willzipfile）' } });
        results.push({ tool: 'unzip_files', result: { success: null, message: 'untested（willdecompressfile）' } });
        results.push({ tool: 'open_file', result: { success: null, message: 'untested（willstartsystemapp）' } });
        results.push({ tool: 'share_file', result: { success: null, message: 'untested（willout）' } });

        complete({
            success: true,
            message: 'filetooldone（nottest）',
            data: { results }
        });
    }

    return {
        file_exists: (params: { path: string; environment?: FileEnvironment }) => wrapToolExecution(file_exists, params),
        move_file: (params: { source: string; destination: string; environment?: FileEnvironment }) => wrapToolExecution(move_file, params),
        copy_file: (params: { source: string; destination: string; recursive?: boolean; source_environment?: FileEnvironment; dest_environment?: FileEnvironment }) => wrapToolExecution(copy_file, params),
        file_info: (params: { path: string; environment?: FileEnvironment }) => wrapToolExecution(file_info, params),
        zip_files: (params: { source: string; destination: string; environment?: FileEnvironment }) => wrapToolExecution(zip_files, params),
        unzip_files: (params: { source: string; destination: string; environment?: FileEnvironment }) => wrapToolExecution(unzip_files, params),
        open_file: (params: { path: string; environment?: FileEnvironment }) => wrapToolExecution(open_file, params),
        share_file: (params: { path: string; title?: string; environment?: FileEnvironment }) => wrapToolExecution(share_file, params),
        main,
    };
})();

exports.file_exists = ExtendedFileTools.file_exists;
exports.move_file = ExtendedFileTools.move_file;
exports.copy_file = ExtendedFileTools.copy_file;
exports.file_info = ExtendedFileTools.file_info;
exports.zip_files = ExtendedFileTools.zip_files;
exports.unzip_files = ExtendedFileTools.unzip_files;
exports.open_file = ExtendedFileTools.open_file;
exports.share_file = ExtendedFileTools.share_file;
exports.main = ExtendedFileTools.main;
