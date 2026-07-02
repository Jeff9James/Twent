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

    interface ToolResponse<T = unknown> {
        success: boolean;
        message: string;
        data?: T;
    }

    type ResolveChatIdParams = {
        chat_id?: string;
        chat_title?: string;
        chat_query?: string;
        chat_index?: number;
        match?: string;
    };

    type ReadMessagesParams = ResolveChatIdParams & {
        order?: string;
        limit?: number;
    };

    type ListChatsParams = {
        query?: string;
        match?: string;
        limit?: number;
        sort_by?: string;
        sort_order?: string;
    };

    type FindChatParams = {
        query: string;
        match?: string;
        index?: number;
    };

    type AgentStatusParams = {
        chat_id: string;
    };

    type ChatWithAgentParams = {
        message: string;
        character_card_name: string;
        chat_id?: string;
        timeout?: number;
    };

    type ChatInfo = {
        id: string;
        title: string;
        messageCount?: number;
        createdAt?: string;
        updatedAt?: string;
        isCurrent?: boolean;
        characterCardName?: string | null;
    };

    type ChatMessageInfo = {
        sender?: string;
        content?: string;
        timestamp?: number;
        roleName?: string;
        provider?: string;
        modelName?: string;
    };

    type CharacterCardInfo = {
        id: string;
        name: string;
        description?: string;
        isDefault?: boolean;
        createdAt?: number;
        updatedAt?: number;
    };

    type ListChatsToolResult = {
        totalCount?: number;
        currentChatId?: string | null;
        chats?: ChatInfo[];
    };

    type FindChatToolResult = {
        matchedCount?: number;
        chat?: ChatInfo | null;
    };

    type GetChatMessagesToolResult = {
        messages?: ChatMessageInfo[];
    };

    type CharacterCardListToolResult = {
        totalCount?: number;
        cards?: CharacterCardInfo[];
    };

    type ChatCreationToolResult = {
        chatId?: string;
    };

    function normalizeMatchMode(match?: string): 'contains' | 'exact' | 'regex' {
        const m = (match || '').trim().toLowerCase();
        if (m === 'exact' || m === 'regex' || m === 'contains') return m;
        return 'contains';
    }

    function asArray<T>(value: unknown): T[] {
        return Array.isArray(value) ? (value as T[]) : [];
    }

    async function list_chats_impl(params: ListChatsParams): Promise<ToolResponse> {
        const query = (params?.query ?? '').toString().trim();
        const matchMode = normalizeMatchMode(params?.match);
        const limitRaw = params && params.limit !== undefined ? Number(params.limit) : undefined;
        const limit = limitRaw !== undefined && !isNaN(limitRaw) ? limitRaw : undefined;
        const sortBy = params?.sort_by ? params.sort_by.toString().trim() : undefined;
        const sortOrder = params?.sort_order ? params.sort_order.toString().trim().toLowerCase() : undefined;

        const listParams: ToolParams = {};
        if (query) listParams.query = query;
        if (matchMode) listParams.match = matchMode;
        if (limit !== undefined) listParams.limit = limit;
        if (sortBy) listParams.sort_by = sortBy;
        if (sortOrder) listParams.sort_order = sortOrder;

        const listResult = (await toolCall('list_chats', listParams)) as ListChatsToolResult;
        const chats = asArray<ChatInfo>(listResult?.chats);
        return {
            success: true,
            message: 'chatlistgetdone',
            data: {
                totalCount: listResult?.totalCount ?? chats.length,
                currentChatId: listResult?.currentChatId ?? null,
                matchedCount: listResult?.totalCount ?? chats.length,
                chats,
            }
        };
    }

    async function find_chat_impl(params: FindChatParams): Promise<ToolResponse> {
        const query = (params?.query ?? '').toString().trim();
        if (!query) {
            throw new Error('Missing parameter: query');
        }

        const matchMode = normalizeMatchMode(params?.match);
        const indexRaw = params && params.index !== undefined ? Number(params.index) : 0;
        const index = isNaN(indexRaw) ? 0 : indexRaw;
        const findParams: ToolParams = { query };
        if (matchMode) findParams.match = matchMode;
        if (index !== undefined) findParams.index = index;
        const findResult = (await toolCall('find_chat', findParams)) as FindChatToolResult;
        const picked = findResult?.chat ?? null;
        if (!picked) {
            throw new Error(`Chat not found by query: ${query}`);
        }

        return {
            success: true,
            message: 'chatdone',
            data: {
                chat: picked,
                matchedCount: findResult?.matchedCount ?? 1,
            }
        };
    }

    async function resolveChatId(params: ResolveChatIdParams): Promise<string> {
        if (params && typeof params.chat_id === 'string' && params.chat_id.trim()) {
            return params.chat_id.trim();
        }

        const title = params && typeof params.chat_title === 'string' ? params.chat_title.trim() : '';
        const query = params && typeof params.chat_query === 'string' ? params.chat_query.trim() : '';
        const matchMode = normalizeMatchMode(params?.match);
        const indexRaw = params && params.chat_index !== undefined ? Number(params.chat_index) : 0;
        const index = isNaN(indexRaw) ? 0 : indexRaw;

        if (!title && !query) {
            throw new Error('Missing parameter: chat_id or chat_title or chat_query is required');
        }

        const needle = title || query;
        const findParams: ToolParams = { query: needle };
        findParams.match = title ? 'exact' : matchMode;
        if (index !== undefined) findParams.index = index;
        const findResult = (await toolCall('find_chat', findParams)) as FindChatToolResult;
        const picked = findResult?.chat ?? null;
        if (!picked?.id) {
            throw new Error(`Chat not found by query: ${needle}`);
        }
        return picked.id;
    }

    async function read_messages_impl(params: ReadMessagesParams): Promise<ToolResponse> {
        const chatId = await resolveChatId(params || {});

        const orderRaw = params && params.order !== undefined ? String(params.order).trim().toLowerCase() : '';
        const order = (orderRaw === 'asc' || orderRaw === 'desc') ? orderRaw : 'desc';

        const limitRaw = params && params.limit !== undefined ? Number(params.limit) : 20;
        const limit = isNaN(limitRaw) ? 20 : limitRaw;

        const result = (await toolCall('get_chat_messages', {
            chat_id: chatId,
            order,
            limit,
        })) as GetChatMessagesToolResult;

        const rawMessages = asArray<ChatMessageInfo>(result?.messages);
        const text = rawMessages
            .map((m) => {
                const role = (m.roleName ?? m.sender ?? '').toString() || 'message';
                const ts = (m.timestamp !== undefined && m.timestamp !== null) ? String(m.timestamp) : '';
                const header = ts ? `[${ts}] ${role}` : role;
                return `${header}:\n${(m.content ?? '').toString()}`;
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

    async function agent_status_impl(params: AgentStatusParams): Promise<ToolResponse> {
        const chatId = (params?.chat_id ?? '').toString().trim();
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

    async function list_character_cards_impl(): Promise<ToolResponse> {
        const result = (await toolCall('list_character_cards', {})) as CharacterCardListToolResult;
        const cards = asArray<CharacterCardInfo>(result?.cards);
        return {
            success: true,
            message: 'rolelistgetdone',
            data: {
                totalCount: result?.totalCount ?? cards.length,
                cards,
            },
        };
    }

    async function chat_with_agent_impl(params: ChatWithAgentParams): Promise<ToolResponse> {
        const message = (params?.message ?? '').toString();
        const characterCardNameInput = (params?.character_card_name ?? '').toString().trim();
        if (!message.trim()) {
            throw new Error('Missing parameter: message');
        }
        if (!characterCardNameInput) {
            throw new Error('Missing parameter: character_card_name');
        }

        let characterCardName = characterCardNameInput;
        let characterCardId = '';
        try {
            const cardResult = (await toolCall('list_character_cards', {})) as CharacterCardListToolResult;
            const cards = asArray<CharacterCardInfo>(cardResult?.cards);
            const targetCard = cards.find((card) => card.name === characterCardNameInput);
            if (!targetCard) {
                throw new Error(`Character card not found: ${characterCardNameInput}`);
            }
            characterCardName = targetCard.name;
            characterCardId = targetCard.id;
        } catch {
            if (!characterCardId) {
                throw new Error(`Character card not found: ${characterCardNameInput}`);
            }
        }

        try {
            await toolCall('start_chat_service', {
                initial_mode: 'BALL',
                keep_if_exists: true,
            });
        } catch {
            // ignore service start errors to avoid blocking agent message
        }

        let chatId = (params?.chat_id ?? '').toString().trim();
        if (!chatId) {
            const lang = (getLang() || '').toLowerCase();
            const group = lang === 'zh' ? 'task' : 'subTask';
            const creation = (await toolCall('create_new_chat', {
                group,
                set_as_current_chat: false,
                character_card_id: characterCardId,
            })) as ChatCreationToolResult;
            chatId = (creation?.chatId ?? '').toString().trim();
            if (!chatId) {
                throw new Error('Failed to create new chat');
            }
        } else {
            const findResult = (await toolCall('find_chat', {
                query: chatId,
                match: 'exact',
                index: 0,
            })) as FindChatToolResult;
            const boundName = findResult?.chat?.characterCardName ?? null;
            if (boundName && boundName !== characterCardName) {
                throw new Error(`Chat ${chatId} alreadyrole ${boundName}，notcanand ${characterCardName} session`);
            }
        }

        const timeoutRaw = params?.timeout !== undefined ? Number(params.timeout) : 10;
        const timeoutSec = isNaN(timeoutRaw) || timeoutRaw <= 0 ? 10 : timeoutRaw;
        const timeoutMs = Math.min(timeoutSec, 60) * 1000;

        const sendPromise = toolCall('send_message_to_ai', {
            message,
            chat_id: chatId,
            role_card_id: characterCardId,
            sender_name: getCallerName() || characterCardName,
        });

        const timeoutPromise = new Promise<null>((resolve) => {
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

    async function wrapToolExecution<P>(func: (params: P) => Promise<ToolResponse>, params: P): Promise<void> {
        try {
            const result = await func(params);
            complete(result);
        } catch (error: unknown) {
            const message = error instanceof Error ? error.message : String(error);
            console.error(`Tool ${func.name} failed unexpectedly`, error);
            complete({
                success: false,
                message: `chatmessagefailed: ${message}`,
            });
        }
    }

    async function wrapToolExecutionNoParams(func: () => Promise<ToolResponse>): Promise<void> {
        try {
            const result = await func();
            complete(result);
        } catch (error: unknown) {
            const message = error instanceof Error ? error.message : String(error);
            console.error(`Tool ${func.name} failed unexpectedly`, error);
            complete({
                success: false,
                message: `chatmessagefailed: ${message}`,
            });
        }
    }

    async function read_messages(params: ReadMessagesParams): Promise<void> {
        return await wrapToolExecution(read_messages_impl, params);
    }

    async function list_chats(params: ListChatsParams): Promise<void> {
        return await wrapToolExecution(list_chats_impl, params);
    }

    async function find_chat(params: FindChatParams): Promise<void> {
        return await wrapToolExecution(find_chat_impl, params);
    }

    async function agent_status(params: AgentStatusParams): Promise<void> {
        return await wrapToolExecution(agent_status_impl, params);
    }

    async function list_character_cards(): Promise<void> {
        return await wrapToolExecutionNoParams(list_character_cards_impl);
    }

    async function chat_with_agent(params: ChatWithAgentParams): Promise<void> {
        return await wrapToolExecution(chat_with_agent_impl, params);
    }

    async function main(): Promise<void> {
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
