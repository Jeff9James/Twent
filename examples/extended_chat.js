/* METADATA
{
    "name": "extended_chat",
    "description": {
        "zh": "chattool：out/chat、cancel、rolechatsendmessage。",
        "en": "Chat toolkit: list/find chats, read messages across chats, bind character cards and send messages."
    },
    "enabledByDefault": true,
    "tools": [
        {
            "name": "list_chats",
            "description": {
                "zh": "outchat（used forget chat_id）。",
                "en": "List and filter chats (to discover chat_id)."
            },
            "parameters": [
                { "name": "query", "description": { "zh": "optional：titleoffkey", "en": "Optional title keyword" }, "type": "string", "required": false },
                { "name": "match", "description": { "zh": "optional：contains/exact/regex（default contains）", "en": "Optional: contains/exact/regex (default contains)" }, "type": "string", "required": false },
                { "name": "limit", "description": { "zh": "optional：mostmanybackitem（default 50）", "en": "Optional max results (default 50)" }, "type": "number", "required": false },
                { "name": "sort_by", "description": { "zh": "optional：updatedAt/createdAt/messageCount（default updatedAt）", "en": "Optional: updatedAt/createdAt/messageCount (default updatedAt)" }, "type": "string", "required": false },
                { "name": "sort_order", "description": { "zh": "optional：asc/desc（default desc）", "en": "Optional: asc/desc (default desc)" }, "type": "string", "required": false }
            ]
        },
        {
            "name": "find_chat",
            "description": {
                "zh": "pertitlechatback chat_id。",
                "en": "Find a single chat by title and return chat_id."
            },
            "parameters": [
                { "name": "query", "description": { "zh": "titleoffkey/correct", "en": "Title keyword/regex" }, "type": "string", "required": true },
                { "name": "match", "description": { "zh": "optional：contains/exact/regex（default contains）", "en": "Optional: contains/exact/regex (default contains)" }, "type": "string", "required": false },
                { "name": "index", "description": { "zh": "optional：whenmanywhenselect N （default 0）", "en": "Optional: pick Nth when multiple matches (default 0)" }, "type": "number", "required": false }
            ]
        },
        {
            "name": "read_messages",
            "description": {
                "zh": "chatmessage（canper chat_id or chat_title ）。",
                "en": "Read messages from a chat (by chat_id or chat_title)."
            },
            "parameters": [
                { "name": "chat_id", "description": { "zh": "chat ID（optional）", "en": "Target chat id (optional)" }, "type": "string", "required": false },
                { "name": "chat_title", "description": { "zh": "chattitle（optional；when chat_id fornullwhenusing）", "en": "Target chat title (optional; used when chat_id is empty)" }, "type": "string", "required": false },
                { "name": "chat_query", "description": { "zh": "optional：titleoffkey（when chat_id/chat_title fornullwhenusing）", "en": "Optional title keyword (used when chat_id/chat_title is empty)" }, "type": "string", "required": false },
                { "name": "chat_index", "description": { "zh": "optional：whenresultmanywhenselect N （default 0）", "en": "Optional: pick Nth when multiple matches (default 0)" }, "type": "number", "required": false },
                { "name": "match", "description": { "zh": "optional：contains/exact/regex（default contains）", "en": "Optional: contains/exact/regex (default contains)" }, "type": "string", "required": false },
                { "name": "order", "description": { "zh": "optional：asc/desc（default desc）", "en": "Optional: asc/desc (default desc)" }, "type": "string", "required": false },
                { "name": "limit", "description": { "zh": "optional：backmessageitem（default 20）", "en": "Optional: max number of messages (default 20)" }, "type": "number", "required": false }
            ]
        },
        {
            "name": "chat_with_agent",
            "description": {
                "zh": "andpairrole agent chat：rolename；chat_id fornullwhenautocreatenewchatbacknew ID。rolesession，notcanmanyrolesession。thistoolcanused forwilltaskother agent orandotherrolestream，throughonlyinuserlightcorrectthisgraphwhenusing；manydown，candonetaskdone。",
                "en": "Chat with the agent for the specified character card name; if chat_id is empty, create a new chat and return its ID. Enforces one role per chat (no sharing between roles). Use this tool to delegate tasks to other agents or communicate with other roles when the user explicitly intends it; otherwise, prefer completing tasks directly without using this tool."
            },
            "parameters": [
                { "name": "message", "description": { "zh": "send AI content", "en": "Message to send to AI" }, "type": "string", "required": true },
                { "name": "character_card_name", "description": { "zh": "rolename", "en": "Character card name" }, "type": "string", "required": true },
                { "name": "chat_id", "description": { "zh": "chat ID（optional；fornullwhennew）", "en": "Target chat id (optional; create new if empty)" }, "type": "string", "required": false },
                { "name": "timeout", "description": { "zh": "optional：waitbacktimeout（default 10）", "en": "Optional timeout seconds to wait for response (default 10)" }, "type": "number", "required": false }
            ]
        },
        {
            "name": "agent_status",
            "description": {
                "zh": "chatinputprocessstate。",
                "en": "Check a chat's input processing status."
            },
            "parameters": [
                { "name": "chat_id", "description": { "zh": "chat ID", "en": "Target chat id" }, "type": "string", "required": true }
            ]
        },
        {
            "name": "list_character_cards",
            "description": {
                "zh": "outrole（used forget character_card_id）。",
                "en": "List all character cards (to discover character_card_id)."
            },
            "parameters": []
        }
    ]
}
*/
const HistoryChat = (function () {
    function normalizeMatchMode(match) {
        const m = (match || '').trim().toLowerCase();
        if (m === 'exact' || m === 'regex' || m === 'contains')
            return m;
        return 'contains';
    }
    function asArray(value) {
        return Array.isArray(value) ? value : [];
    }
    async function list_chats_impl(params) {
        var _a, _b, _c, _d;
        const query = ((_a = params === null || params === void 0 ? void 0 : params.query) !== null && _a !== void 0 ? _a : '').toString().trim();
        const matchMode = normalizeMatchMode(params === null || params === void 0 ? void 0 : params.match);
        const limitRaw = params && params.limit !== undefined ? Number(params.limit) : undefined;
        const limit = limitRaw !== undefined && !isNaN(limitRaw) ? limitRaw : undefined;
        const sortBy = (params === null || params === void 0 ? void 0 : params.sort_by) ? params.sort_by.toString().trim() : undefined;
        const sortOrder = (params === null || params === void 0 ? void 0 : params.sort_order) ? params.sort_order.toString().trim().toLowerCase() : undefined;
        const listParams = {};
        if (query)
            listParams.query = query;
        if (matchMode)
            listParams.match = matchMode;
        if (limit !== undefined)
            listParams.limit = limit;
        if (sortBy)
            listParams.sort_by = sortBy;
        if (sortOrder)
            listParams.sort_order = sortOrder;
        const listResult = (await toolCall('list_chats', listParams));
        const chats = asArray(listResult === null || listResult === void 0 ? void 0 : listResult.chats);
        return {
            success: true,
            message: 'chatlistgetdone',
            data: {
                totalCount: (_b = listResult === null || listResult === void 0 ? void 0 : listResult.totalCount) !== null && _b !== void 0 ? _b : chats.length,
                currentChatId: (_c = listResult === null || listResult === void 0 ? void 0 : listResult.currentChatId) !== null && _c !== void 0 ? _c : null,
                matchedCount: (_d = listResult === null || listResult === void 0 ? void 0 : listResult.totalCount) !== null && _d !== void 0 ? _d : chats.length,
                chats,
            }
        };
    }
    async function find_chat_impl(params) {
        var _a, _b, _c;
        const query = ((_a = params === null || params === void 0 ? void 0 : params.query) !== null && _a !== void 0 ? _a : '').toString().trim();
        if (!query) {
            throw new Error('Missing parameter: query');
        }
        const matchMode = normalizeMatchMode(params === null || params === void 0 ? void 0 : params.match);
        const indexRaw = params && params.index !== undefined ? Number(params.index) : 0;
        const index = isNaN(indexRaw) ? 0 : indexRaw;
        const findParams = { query };
        if (matchMode)
            findParams.match = matchMode;
        if (index !== undefined)
            findParams.index = index;
        const findResult = (await toolCall('find_chat', findParams));
        const picked = (_b = findResult === null || findResult === void 0 ? void 0 : findResult.chat) !== null && _b !== void 0 ? _b : null;
        if (!picked) {
            throw new Error(`Chat not found by query: ${query}`);
        }
        return {
            success: true,
            message: 'chatdone',
            data: {
                chat: picked,
                matchedCount: (_c = findResult === null || findResult === void 0 ? void 0 : findResult.matchedCount) !== null && _c !== void 0 ? _c : 1,
            }
        };
    }
    async function resolveChatId(params) {
        var _a;
        if (params && typeof params.chat_id === 'string' && params.chat_id.trim()) {
            return params.chat_id.trim();
        }
        const title = params && typeof params.chat_title === 'string' ? params.chat_title.trim() : '';
        const query = params && typeof params.chat_query === 'string' ? params.chat_query.trim() : '';
        const matchMode = normalizeMatchMode(params === null || params === void 0 ? void 0 : params.match);
        const indexRaw = params && params.chat_index !== undefined ? Number(params.chat_index) : 0;
        const index = isNaN(indexRaw) ? 0 : indexRaw;
        if (!title && !query) {
            throw new Error('Missing parameter: chat_id or chat_title or chat_query is required');
        }
        const needle = title || query;
        const findParams = { query: needle };
        findParams.match = title ? 'exact' : matchMode;
        if (index !== undefined)
            findParams.index = index;
        const findResult = (await toolCall('find_chat', findParams));
        const picked = (_a = findResult === null || findResult === void 0 ? void 0 : findResult.chat) !== null && _a !== void 0 ? _a : null;
        if (!(picked === null || picked === void 0 ? void 0 : picked.id)) {
            throw new Error(`Chat not found by query: ${needle}`);
        }
        return picked.id;
    }
    async function read_messages_impl(params) {
        const chatId = await resolveChatId(params || {});
        const orderRaw = params && params.order !== undefined ? String(params.order).trim().toLowerCase() : '';
        const order = (orderRaw === 'asc' || orderRaw === 'desc') ? orderRaw : 'desc';
        const limitRaw = params && params.limit !== undefined ? Number(params.limit) : 20;
        const limit = isNaN(limitRaw) ? 20 : limitRaw;
        const result = (await toolCall('get_chat_messages', {
            chat_id: chatId,
            order,
            limit,
        }));
        const rawMessages = asArray(result === null || result === void 0 ? void 0 : result.messages);
        const text = rawMessages
            .map((m) => {
            var _a, _b, _c;
            const role = ((_b = (_a = m.roleName) !== null && _a !== void 0 ? _a : m.sender) !== null && _b !== void 0 ? _b : '').toString() || 'message';
            const ts = (m.timestamp !== undefined && m.timestamp !== null) ? String(m.timestamp) : '';
            const header = ts ? `[${ts}] ${role}` : role;
            return `${header}:\n${((_c = m.content) !== null && _c !== void 0 ? _c : '').toString()}`;
        })
            .join('\n\n');
        return {
            success: true,
            message: 'chatmessagedone',
            data: {
                result,
                text,
            },
        };
    }
    async function agent_status_impl(params) {
        var _a;
        const chatId = ((_a = params === null || params === void 0 ? void 0 : params.chat_id) !== null && _a !== void 0 ? _a : '').toString().trim();
        if (!chatId) {
            throw new Error('Missing parameter: chat_id');
        }
        const result = await toolCall('agent_status', { chat_id: chatId });
        return {
            success: true,
            message: 'chatstatedone',
            data: {
                result,
            },
        };
    }
    async function list_character_cards_impl() {
        var _a;
        const result = (await toolCall('list_character_cards', {}));
        const cards = asArray(result === null || result === void 0 ? void 0 : result.cards);
        return {
            success: true,
            message: 'rolelistgetdone',
            data: {
                totalCount: (_a = result === null || result === void 0 ? void 0 : result.totalCount) !== null && _a !== void 0 ? _a : cards.length,
                cards,
            },
        };
    }
    async function chat_with_agent_impl(params) {
        var _a, _b, _c, _d, _e, _f;
        const message = ((_a = params === null || params === void 0 ? void 0 : params.message) !== null && _a !== void 0 ? _a : '').toString();
        const characterCardNameInput = ((_b = params === null || params === void 0 ? void 0 : params.character_card_name) !== null && _b !== void 0 ? _b : '').toString().trim();
        if (!message.trim()) {
            throw new Error('Missing parameter: message');
        }
        if (!characterCardNameInput) {
            throw new Error('Missing parameter: character_card_name');
        }
        let characterCardName = characterCardNameInput;
        let characterCardId = '';
        try {
            const cardResult = (await toolCall('list_character_cards', {}));
            const cards = asArray(cardResult === null || cardResult === void 0 ? void 0 : cardResult.cards);
            const targetCard = cards.find((card) => card.name === characterCardNameInput);
            if (!targetCard) {
                throw new Error(`Character card not found: ${characterCardNameInput}`);
            }
            characterCardName = targetCard.name;
            characterCardId = targetCard.id;
        }
        catch (_g) {
            if (!characterCardId) {
                throw new Error(`Character card not found: ${characterCardNameInput}`);
            }
        }
        try {
            await toolCall('start_chat_service', {
                initial_mode: 'BALL',
                keep_if_exists: true,
            });
        }
        catch (_h) {
            // ignore service start errors to avoid blocking agent message
        }
        let chatId = ((_c = params === null || params === void 0 ? void 0 : params.chat_id) !== null && _c !== void 0 ? _c : '').toString().trim();
        if (!chatId) {
            const lang = (getLang() || '').toLowerCase();
            const group = lang === 'zh' ? 'task' : 'subTask';
            const creation = (await toolCall('create_new_chat', {
                group,
                set_as_current_chat: false,
                character_card_id: characterCardId,
            }));
            chatId = ((_d = creation === null || creation === void 0 ? void 0 : creation.chatId) !== null && _d !== void 0 ? _d : '').toString().trim();
            if (!chatId) {
                throw new Error('Failed to create new chat');
            }
        }
        else {
            const findResult = (await toolCall('find_chat', {
                query: chatId,
                match: 'exact',
                index: 0,
            }));
            const boundName = (_f = (_e = findResult === null || findResult === void 0 ? void 0 : findResult.chat) === null || _e === void 0 ? void 0 : _e.characterCardName) !== null && _f !== void 0 ? _f : null;
            if (boundName && boundName !== characterCardName) {
                throw new Error(`Chat ${chatId} alreadyrole ${boundName}，notcanand ${characterCardName} session`);
            }
        }
        const timeoutRaw = (params === null || params === void 0 ? void 0 : params.timeout) !== undefined ? Number(params.timeout) : 10;
        const timeoutSec = isNaN(timeoutRaw) || timeoutRaw <= 0 ? 10 : timeoutRaw;
        const timeoutMs = Math.min(timeoutSec, 60) * 1000;
        const sendPromise = toolCall('send_message_to_ai', {
            message,
            chat_id: chatId,
            role_card_id: characterCardId,
            sender_name: getCallerName() || characterCardName,
        });
        const timeoutPromise = new Promise((resolve) => {
            setTimeout(() => resolve(null), timeoutMs);
        });
        const sendResult = await Promise.race([sendPromise, timeoutPromise]);
        if (sendResult === null) {
            return {
                success: true,
                message: `alreadysend ${characterCardName}，waitresponsetimeout（${timeoutSec}s）`,
                data: {
                    chat_id: chatId,
                    timeout: true,
                    hint: 'canwithvia agent_status this agent yesnoalreadyprocessyouissue。',
                },
            };
        }
        return {
            success: true,
            message: `message ${characterCardName}`,
            data: {
                chat_id: chatId,
                result: sendResult,
            },
        };
    }
    async function wrapToolExecution(func, params) {
        try {
            const result = await func(params);
            complete(result);
        }
        catch (error) {
            const message = error instanceof Error ? error.message : String(error);
            console.error(`Tool ${func.name} failed unexpectedly`, error);
            complete({
                success: false,
                message: `chatmessagefailed: ${message}`,
            });
        }
    }
    async function wrapToolExecutionNoParams(func) {
        try {
            const result = await func();
            complete(result);
        }
        catch (error) {
            const message = error instanceof Error ? error.message : String(error);
            console.error(`Tool ${func.name} failed unexpectedly`, error);
            complete({
                success: false,
                message: `chatmessagefailed: ${message}`,
            });
        }
    }
    async function read_messages(params) {
        return await wrapToolExecution(read_messages_impl, params);
    }
    async function list_chats(params) {
        return await wrapToolExecution(list_chats_impl, params);
    }
    async function find_chat(params) {
        return await wrapToolExecution(find_chat_impl, params);
    }
    async function agent_status(params) {
        return await wrapToolExecution(agent_status_impl, params);
    }
    async function list_character_cards() {
        return await wrapToolExecutionNoParams(list_character_cards_impl);
    }
    async function chat_with_agent(params) {
        return await wrapToolExecution(chat_with_agent_impl, params);
    }
    async function main() {
        complete({
            success: true,
            message: 'extended_chat toolalready',
            data: {
                hint: 'Use extended_chat:read_messages or extended_chat:list_character_cards.',
            },
        });
    }
    return {
        list_chats,
        find_chat,
        read_messages,
        chat_with_agent,
        agent_status,
        list_character_cards,
        main,
    };
})();
exports.list_chats = HistoryChat.list_chats;
exports.find_chat = HistoryChat.find_chat;
exports.read_messages = HistoryChat.read_messages;
exports.chat_with_agent = HistoryChat.chat_with_agent;
exports.agent_status = HistoryChat.agent_status;
exports.list_character_cards = HistoryChat.list_character_cards;
exports.main = HistoryChat.main;
