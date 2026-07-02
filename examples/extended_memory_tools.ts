/* METADATA
{
    "name": "extended_memory_tools",
    "description": {
        "zh": "tool：create/update/delete/link，withandupdateusercapability（defaulttoolmediumonly query/get）。",
        "en": "Extended memory tools: create/update/delete/link memories and update user preferences (default tools only keep query/get)."
    },
    "enabledByDefault": true,
    "tools": [
        {
            "name": "create_memory",
            "description": { "zh": "createnewnode。", "en": "Create a new memory node." },
            "parameters": [
                { "name": "title", "description": { "zh": "title", "en": "Memory title" }, "type": "string", "required": true },
                { "name": "content", "description": { "zh": "content", "en": "Memory content" }, "type": "string", "required": true },
                { "name": "content_type", "description": { "zh": "optional：contenttype，default text/plain", "en": "Optional: content type (default: text/plain)" }, "type": "string", "required": false },
                { "name": "source", "description": { "zh": "optional：，default ai_created", "en": "Optional: source (default: ai_created)" }, "type": "string", "required": false },
                { "name": "folder_path", "description": { "zh": "optional：filepath，defaultnull", "en": "Optional: folder path (default: empty)" }, "type": "string", "required": false }
            ]
        },
        {
            "name": "update_memory",
            "description": { "zh": "pertitleupdatealreadynode。", "en": "Update an existing memory node by title." },
            "parameters": [
                { "name": "old_title", "description": { "zh": "originaltitle（used for）", "en": "Old title (to locate the memory)" }, "type": "string", "required": true },
                { "name": "new_title", "description": { "zh": "optional：newtitle（）", "en": "Optional: new title (rename)" }, "type": "string", "required": false },
                { "name": "content", "description": { "zh": "optional：newcontent", "en": "Optional: new content" }, "type": "string", "required": false },
                { "name": "content_type", "description": { "zh": "optional：contenttype", "en": "Optional: content type" }, "type": "string", "required": false },
                { "name": "source", "description": { "zh": "optional：", "en": "Optional: source" }, "type": "string", "required": false },
                { "name": "credibility", "description": { "zh": "optional：can 0-1", "en": "Optional: credibility 0-1" }, "type": "number", "required": false },
                { "name": "importance", "description": { "zh": "optional：important 0-1", "en": "Optional: importance 0-1" }, "type": "number", "required": false },
                { "name": "folder_path", "description": { "zh": "optional：filepath", "en": "Optional: folder path" }, "type": "string", "required": false },
                { "name": "tags", "description": { "zh": "optional：tag（string）", "en": "Optional: tags (comma-separated string)" }, "type": "string", "required": false }
            ]
        },
        {
            "name": "delete_memory",
            "description": { "zh": "pertitledeletenode（notcan）。", "en": "Delete a memory node by title (irreversible)." },
            "parameters": [
                { "name": "title", "description": { "zh": "wantdeletetitle", "en": "Memory title to delete" }, "type": "string", "required": true }
            ]
        },
        {
            "name": "link_memories",
            "description": { "zh": "createitembetweenlink。", "en": "Create a semantic link between two memories." },
            "parameters": [
                { "name": "source_title", "description": { "zh": "title", "en": "Source memory title" }, "type": "string", "required": true },
                { "name": "target_title", "description": { "zh": "title", "en": "Target memory title" }, "type": "string", "required": true },
                { "name": "link_type", "description": { "zh": "optional：offtype，default related", "en": "Optional: link type (default: related)" }, "type": "string", "required": false },
                { "name": "weight", "description": { "zh": "optional： 0-1，default 0.7", "en": "Optional: weight 0-1 (default: 0.7)" }, "type": "number", "required": false },
                { "name": "description", "description": { "zh": "optional：offdescription", "en": "Optional: relationship description" }, "type": "string", "required": false }
            ]
        },
        {
            "name": "update_user_preferences",
            "description": { "zh": "updateuserinformation（missingfield）。", "en": "Update user preferences (provide at least one field)." },
            "parameters": [
                { "name": "birth_date", "description": { "zh": "optional：outday（Unix whenbetween）", "en": "Optional: birth date (Unix ms timestamp)" }, "type": "number", "required": false },
                { "name": "gender", "description": { "zh": "optional：", "en": "Optional: gender" }, "type": "string", "required": false },
                { "name": "personality", "description": { "zh": "optional：", "en": "Optional: personality" }, "type": "string", "required": false },
                { "name": "identity", "description": { "zh": "optional：/role", "en": "Optional: identity/role" }, "type": "string", "required": false },
                { "name": "occupation", "description": { "zh": "optional：", "en": "Optional: occupation" }, "type": "string", "required": false },
                { "name": "ai_style", "description": { "zh": "optional： AI ", "en": "Optional: preferred AI interaction style" }, "type": "string", "required": false }
            ]
        }
    ]
}
*/

const ExtendedMemoryTools = (function () {

    interface ToolResponse {
        success: boolean;
        message: string;
        data?: any;
    }

    async function create_memory(params: { title: string; content: string; content_type?: string; source?: string; folder_path?: string }): Promise<ToolResponse> {
        const result = await Tools.Memory.create(params.title, params.content, params.content_type, params.source, params.folder_path);
        return { success: typeof result === 'string' && result.length > 0, message: 'createdone', data: result };
    }

    async function update_memory(params: { old_title: string; new_title?: string; content?: string; content_type?: string; source?: string; credibility?: number; importance?: number; folder_path?: string; tags?: string }): Promise<ToolResponse> {
        const result = await Tools.Memory.update(params.old_title, {
            newTitle: params.new_title,
            content: params.content,
            contentType: params.content_type,
            source: params.source,
            credibility: params.credibility,
            importance: params.importance,
            folderPath: params.folder_path,
            tags: params.tags,
        });
        return { success: typeof result === 'string' && result.length > 0, message: 'updatedone', data: result };
    }

    async function delete_memory(params: { title: string }): Promise<ToolResponse> {
        const result = await Tools.Memory.deleteMemory(params.title);
        return { success: typeof result === 'string' && result.length > 0, message: 'deletedone', data: result };
    }

    async function link_memories(params: { source_title: string; target_title: string; link_type?: string; weight?: number; description?: string }): Promise<ToolResponse> {
        const result = await Tools.Memory.link(params.source_title, params.target_title, params.link_type, params.weight, params.description);
        return { success: !!result, message: 'linkcreatedone', data: result };
    }

    async function update_user_preferences(params: { birth_date?: number; gender?: string; personality?: string; identity?: string; occupation?: string; ai_style?: string }): Promise<ToolResponse> {
        const toolParams: ToolParams = {};
        if (params.birth_date !== undefined) toolParams.birth_date = params.birth_date;
        if (params.gender !== undefined) toolParams.gender = params.gender;
        if (params.personality !== undefined) toolParams.personality = params.personality;
        if (params.identity !== undefined) toolParams.identity = params.identity;
        if (params.occupation !== undefined) toolParams.occupation = params.occupation;
        if (params.ai_style !== undefined) toolParams.ai_style = params.ai_style;

        const result = await toolCall({ name: "update_user_preferences", params: toolParams });
        const success = typeof result === 'string' ? result.length > 0 : !!result;
        return { success, message: 'userupdatedone', data: result };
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

        results.push({ tool: 'create_memory', result: { success: null, message: 'untested（will）' } });
        results.push({ tool: 'update_memory', result: { success: null, message: 'untested（will）' } });
        results.push({ tool: 'delete_memory', result: { success: null, message: 'untested（willdeletedata）' } });
        results.push({ tool: 'link_memories', result: { success: null, message: 'untested（willlink）' } });
        results.push({ tool: 'update_user_preferences', result: { success: null, message: 'untested（willuser）' } });

        complete({
            success: true,
            message: "tooldone（nottest）",
            data: { results }
        });
    }

    return {
        create_memory: (params: { title: string; content: string; content_type?: string; source?: string; folder_path?: string }) => wrapToolExecution(create_memory, params),
        update_memory: (params: { old_title: string; new_title?: string; content?: string; content_type?: string; source?: string; credibility?: number; importance?: number; folder_path?: string; tags?: string }) => wrapToolExecution(update_memory, params),
        delete_memory: (params: { title: string }) => wrapToolExecution(delete_memory, params),
        link_memories: (params: { source_title: string; target_title: string; link_type?: string; weight?: number; description?: string }) => wrapToolExecution(link_memories, params),
        update_user_preferences: (params: { birth_date?: number; gender?: string; personality?: string; identity?: string; occupation?: string; ai_style?: string }) => wrapToolExecution(update_user_preferences, params),
        main,
    };
})();

exports.create_memory = ExtendedMemoryTools.create_memory;
exports.update_memory = ExtendedMemoryTools.update_memory;
exports.delete_memory = ExtendedMemoryTools.delete_memory;
exports.link_memories = ExtendedMemoryTools.link_memories;
exports.update_user_preferences = ExtendedMemoryTools.update_user_preferences;
exports.main = ExtendedMemoryTools.main;
