/*
METADATA
{
    "name": "daily_life",
    "description": { "zh": "daytoolset：daywhenbetween、devicestate、/memory、、reminder、alarm、sms、phone、simpleitemmessagesend、QQsimpleitemmessagesend、release、、section、Wi‑Fi onoff、graph、according、deepmode、scheduledbetween AI nextscheduledtask。", "en": "Daily life utilities: date/time, device status, battery/memory overview, weather lookup, reminders, alarms, SMS, calls, single-message WeChat send, single-message QQ send, Moments posting, flashlight, volume control, Wi‑Fi toggle, screenshots, photos, dark mode, wake AI at a specified time for a one-time scheduled task." },
    "enabledByDefault": true,
    "tools": [
        {
            "name": "get_current_date",
            "description": { "zh": "getcurrentdayandwhenbetween，supportmanytypeformat", "en": "Get the current date and time in various formats." },
            "parameters": [
                {
                    "name": "format",
                    "description": { "zh": "dayformat（'short'simpleshortformat, 'medium'mediumetc.format, 'long'completeformat，orcustomformat）", "en": "Date format: 'short', 'medium', 'long', or a custom format." },
                    "type": "string",
                    "required": false
                }
            ]
        },
        {
            "name": "device_status",
            "description": { "zh": "getdevicestateinformation，includingandmemoryusing", "en": "Get device status information, including battery and memory usage." },
            "parameters": []
        },
        {
            "name": "set_reminder",
            "description": { "zh": "createreminderoritem。", "en": "Create a reminder or to-do item." },
            "parameters": [
                {
                    "name": "title",
                    "description": { "zh": "reminderoritemtitle", "en": "Title of the reminder or to-do item." },
                    "type": "string",
                    "required": true
                },
                {
                    "name": "description",
                    "description": { "zh": "reminderdetailedinformation", "en": "Additional details for the reminder (optional)." },
                    "type": "string",
                    "required": false
                },
                {
                    "name": "due_date",
                    "description": { "zh": "remindertoday（ISOstringformat）", "en": "Due date of the reminder (ISO string)." },
                    "type": "string",
                    "required": false
                }
            ]
        },
        {
            "name": "schedule_one_time_task",
            "description": { "zh": "inscheduledbetween AI nextscheduledtask（chat/role/sender defaultusing getChatId/getCallerCardId/getCallerName）。", "en": "Wake the AI at a specified time to execute a one-time scheduled task (chat/role/sender default to getChatId/getCallerCardId/getCallerName)." },
            "parameters": [
                {
                    "name": "trigger_time",
                    "description": { "zh": "triggerwhenbetween（format，currentwhenbetween：2026-01-04 10:30、2026-01-04 10:30:00、2026-01-04T10:30:00、2026-01-04）", "en": "Trigger time (format examples, not current time: 2026-01-04 10:30, 2026-01-04 10:30:00, 2026-01-04T10:30:00, 2026-01-04)." },
                    "type": "string",
                    "required": true
                },
                {
                    "name": "message",
                    "description": { "zh": "messagecontent（optional）", "en": "Wake message content (optional)." },
                    "type": "string",
                    "required": false
                },
            ]
        },
        {
            "name": "set_alarm",
            "description": { "zh": "indeviceupsettingsalarm。", "en": "Set an alarm on the device." },
            "parameters": [
                {
                    "name": "hour",
                    "description": { "zh": "alarmsmallwhen（0-23）", "en": "Alarm hour (0-23)." },
                    "type": "number",
                    "required": true
                },
                {
                    "name": "minute",
                    "description": { "zh": "alarm（0-59）", "en": "Alarm minute (0-59)." },
                    "type": "number",
                    "required": true
                },
                {
                    "name": "message",
                    "description": { "zh": "alarmtag", "en": "Alarm label." },
                    "type": "string",
                    "required": true
                },
                {
                    "name": "days",
                    "description": { "zh": "repeatalarm（array，1=day，7=）", "en": "Repeat days for the alarm (number array, 1=Sunday, 7=Saturday)." },
                    "type": "array",
                    "required": false
                }
            ]
        },
        {
            "name": "send_message",
            "description": { "zh": "sendsms", "en": "Send an SMS message." },
            "parameters": [
                {
                    "name": "phone_number",
                    "description": { "zh": "phone", "en": "Recipient phone number." },
                    "type": "string",
                    "required": true
                },
                {
                    "name": "message",
                    "description": { "zh": "smscontent", "en": "SMS message content." },
                    "type": "string",
                    "required": true
                }
            ]
        },
        {
            "name": "wechat_send_message",
            "description": { "zh": "viasendtextmessage，start，byuserselectcontactconfirmsend。", "en": "Send a text message via WeChat by opening the share UI; the user selects the contact and confirms sending." },
            "parameters": [
                {
                    "name": "message",
                    "description": { "zh": "wantsendtextcontent", "en": "Text content to send." },
                    "type": "string",
                    "required": true
                }
            ]
        },
        {
            "name": "qq_send_message",
            "description": { "zh": "viaQQsendtextmessage，startQQ，byuserselectcontactconfirmsend。", "en": "Send a text message via QQ by opening the share UI; the user selects the contact and confirms sending." },
            "parameters": [
                {
                    "name": "message",
                    "description": { "zh": "wantsendtextcontent", "en": "Text content to send." },
                    "type": "string",
                    "required": true
                }
            ]
        },
        {
            "name": "wechat_post_moments",
            "description": { "zh": "viatextcontent，startedit，byuserconfirmbacksend。", "en": "Post text to WeChat Moments by opening the editor with prefilled content; the user confirms and posts." },
            "parameters": [
                {
                    "name": "message",
                    "description": { "zh": "wantreleasetotextcontent", "en": "Text content to post to Moments." },
                    "type": "string",
                    "required": true
                }
            ]
        },
        {
            "name": "make_phone_call",
            "description": { "zh": "phone", "en": "Make a phone call." },
            "parameters": [
                {
                    "name": "phone_number",
                    "description": { "zh": "wantphone", "en": "Phone number to dial." },
                    "type": "string",
                    "required": true
                },
                {
                    "name": "emergency",
                    "description": { "zh": "yesnoforurgent", "en": "Whether this is an emergency call." },
                    "type": "boolean",
                    "required": false
                }
            ]
        },
        {
            "name": "search_weather",
            "description": { "zh": "currentinformation", "en": "Search current weather information." },
            "parameters": [
                {
                    "name": "location",
                    "description": { "zh": "want（nameor'current'current）", "en": "Location to query (city name or 'current' for current location)." },
                    "type": "string",
                    "required": false
                }
            ]
        },
        {
            "name": "toggle_flashlight",
            "description": { "zh": "openoroff", "en": "Turn the flashlight on or off." },
            "parameters": [
                {
                    "name": "state",
                    "description": { "zh": "state：'on'open，'off'off", "en": "Flashlight state: 'on' to turn on, 'off' to turn off." },
                    "type": "string",
                    "required": true
                }
            ]
        },
        {
            "name": "adjust_volume",
            "description": { "zh": "sectiondevice，viaperkeyactuallynow", "en": "Adjust device volume by simulating key presses." },
            "parameters": [
                {
                    "name": "action",
                    "description": { "zh": "sectionaction：'up'，'down'small，'mute'", "en": "Volume action: 'up' to increase, 'down' to decrease, 'mute' to mute." },
                    "type": "string",
                    "required": true
                },
                {
                    "name": "count",
                    "description": { "zh": "perkeynext，defaults to1next", "en": "Number of key presses (default: 1)." },
                    "type": "number",
                    "required": false
                }
            ]
        },
        {
            "name": "toggle_wifi",
            "description": { "zh": "openoroffWi-Fi", "en": "Turn Wi-Fi on or off." },
            "parameters": [
                {
                    "name": "state",
                    "description": { "zh": "Wi-Fistate：'on'open，'off'off", "en": "Wi-Fi state: 'on' to enable, 'off' to disable." },
                    "type": "string",
                    "required": true
                }
            ]
        },
        {
            "name": "take_screenshot",
            "description": { "zh": "current", "en": "Take a screenshot of the current screen." },
            "parameters": [
                {
                    "name": "file_path",
                    "description": { "zh": "graphsavepath，e.g. /sdcard/Pictures/screenshot.png。ifnot，willusingdefaultpathandwhenbetweenfile。", "en": "Screenshot save path, e.g. /sdcard/Pictures/screenshot.png. If omitted, a default path with a timestamp filename will be used." },
                    "type": "string",
                    "required": false
                }
            ]
        },
        {
            "name": "take_photo",
            "description": { "zh": "openappaccording", "en": "Open the camera app to take a photo." },
            "parameters": []
        },
        {
            "name": "toggle_dark_mode",
            "description": { "zh": "systemdeepmode（dark）", "en": "Toggle system dark mode (dark theme)." },
            "parameters": [
                {
                    "name": "state",
                    "description": { "zh": "mode：'on'on, 'off'off, 'auto'auto", "en": "Mode: 'on' to enable, 'off' to disable, 'auto' for automatic." },
                    "type": "string",
                    "required": true
                }
            ]
        }
    ]
}
*/

const dailyLife = (function () {
    /**
     * Get the current date and time in various formats
     * @param params - Optional parameters including format
     */
    async function get_current_date(params: { format?: string }): Promise<any> {
        try {
            const format = params.format || 'medium';
            const now = new Date();

            let formattedDate: string;

            switch (format) {
                case 'short':
                    formattedDate = now.toLocaleDateString();
                    break;
                case 'long':
                    formattedDate = now.toLocaleDateString(undefined, {
                        weekday: 'long',
                        year: 'numeric',
                        month: 'long',
                        day: 'numeric',
                        hour: '2-digit',
                        minute: '2-digit',
                        second: '2-digit'
                    });
                    break;
                case 'medium':
                default:
                    formattedDate = now.toLocaleDateString(undefined, {
                        year: 'numeric',
                        month: 'short',
                        day: 'numeric',
                        hour: '2-digit',
                        minute: '2-digit'
                    });
                    break;
            }

            return {
                timestamp: now.getTime(),
                iso: now.toISOString(),
                formatted: formattedDate,
                date: {
                    year: now.getFullYear(),
                    month: now.getMonth() + 1,
                    day: now.getDate(),
                    weekday: now.toLocaleDateString(undefined, { weekday: 'long' })
                },
                time: {
                    hours: now.getHours(),
                    minutes: now.getMinutes(),
                    seconds: now.getSeconds()
                }
            };
        } catch (error) {
            console.error(`[get_current_date] error: ${error.message}`);
            console.error(error.stack);
            throw error;
        }
    }

    /**
     * Get device status information
     */
    async function device_status(): Promise<any> {
        try {
            // Get device information using the System tool
            const deviceInfo = await Tools.System.getDeviceInfo();

            return {
                battery: {
                    level: deviceInfo.batteryLevel,
                    charging: deviceInfo.batteryCharging
                },
                memory: {
                    total: deviceInfo.totalMemory,
                    available: deviceInfo.availableMemory
                },
                storage: {
                    total: deviceInfo.totalStorage,
                    available: deviceInfo.availableStorage
                },
                device: {
                    model: deviceInfo.model,
                    manufacturer: deviceInfo.manufacturer,
                    androidVersion: deviceInfo.androidVersion
                },
                network: deviceInfo.networkType
            };
        } catch (error) {
            throw new Error(`Failed to get device status: ${error.message}`);
        }
    }

    /**
     * Search for current weather information
     * @param params - Parameters with optional location
     */
    async function search_weather(params: { location?: string }): Promise<any> {
        try {
            const location = params.location || "current";

            const searchUrl = location === "current" ?
                "https://www.baidu.com/s?wd=current" :
                `https://www.baidu.com/s?wd=${encodeURIComponent(location + " ")}`;

            console.log(`information: ${searchUrl}`);

            const result = await Tools.Net.visit(searchUrl);

            const extractedInfo = extractWeatherInfo(result.content);

            return {
                success: true,
                query: location === "current" ? "current" : `${location} `,
                location: location,
                timestamp: new Date().toISOString(),
                url: result.url,
                title: result.title,
                weather_info: extractedInfo,
                note: "datacontent，only。"
            };
        } catch (error) {
            console.error(`[search_weather] error: ${error.message}`);
            console.error(error.stack);

            throw new Error(`getinformationfailed: ${error.message}`);
        }
    }

    /**
     */
    function extractWeatherInfo(content: string): string {
        const cleanContent = content
            .replace(/<\/?[^>]+(>|$)/g, " ") // simplesimpleHTMLtag
            .replace(/\s+/g, " ")            // compressmanynullwhite
            .trim();

        const maxLength = 1500; // backmorecontent

        return cleanContent.length > maxLength ?
            cleanContent.substring(0, maxLength) + "..." :
            cleanContent;
    }

    /**
     * Set a reminder or to-do item
     * @param params - Parameters with reminder details
     */
    async function set_reminder(params: { title: string; description?: string; due_date?: string }): Promise<any> {
        try {
            if (!params.title) {
                throw new Error("Reminder title is required");
            }

            console.log("createreminder...");
            console.log("usingIntentcreatecalendarevent...");

            // createIntent
            const intent = new Intent(IntentAction.ACTION_INSERT);
            intent.setData("content://com.android.calendar/events");

            intent.putExtra("title", params.title);
            if (params.description) {
                intent.putExtra("description", params.description);
            }

            if (params.due_date) {
                const dueDate = new Date(params.due_date);
                const beginTime = dueDate.getTime();
                const endTime = beginTime + 3600000; // default1smallwhenback
                intent.putExtra("beginTime", beginTime);
                intent.putExtra("endTime", endTime);

                intent.putExtra("eventTimezone", "UTC");
                intent.putExtra("allDay", false);
            } else {
                const now = new Date();
                const beginTime = now.getTime();
                const endTime = beginTime + 3600000;
                intent.putExtra("beginTime", beginTime);
                intent.putExtra("endTime", endTime);

                intent.putExtra("eventTimezone", "UTC");
                intent.putExtra("allDay", false);
            }

            // settingsreminder
            intent.putExtra("hasAlarm", 1);

            intent.addFlag(IntentFlag.ACTIVITY_NEW_TASK);

            // startIntent
            const result = await intent.start();

            // backresult
            return {
                success: true,
                message: "remindercreatesuccess",
                title: params.title,
                description: params.description || undefined,
                due_date: params.due_date || undefined,
                method: "implicit_intent",
                raw_result: result
            };
        } catch (error) {
            console.error(`[set_reminder] error: ${error.message}`);
            console.error(error.stack);

            return {
                success: false,
                message: `createreminderfailed: ${error.message}`,
                title: params.title,
                description: params.description || undefined,
                due_date: params.due_date || undefined,
                error: error.message
            };
        }
    }

    /**
     * Create a one-time scheduled workflow to send a reminder message to a chat.
     */
    async function schedule_one_time_task(params: {
        trigger_time: string;
        message?: string;
    }): Promise<any> {
        if (!params.trigger_time) {
            throw new Error("trigger_time is required");
        }

        const resolvedChatId = getChatId();
        if (!resolvedChatId) {
            throw new Error("chat_id is required (call from a chat context)");
        }

        const resolvedRoleCardId = getCallerCardId();
        const resolvedSenderName = getCallerName();
        const resolvedLang = getLang();
        const workflowName = resolvedLang?.toLowerCase()?.startsWith("zh")
            ? `nextscheduledtask ${params.trigger_time}`
            : `One-time scheduled task ${params.trigger_time}`;
        const description = resolvedLang?.toLowerCase()?.startsWith("zh")
            ? `nextscheduledtask，triggerwhenbetween ${params.trigger_time}`
            : `One-time scheduled task at ${params.trigger_time}`;
        const messageContent = params.message || `[autotask] whenbetweento，startnextscheduledtask。nowinyes ${params.trigger_time}`;

        const created = await Tools.Workflow.create(workflowName, description, null, null, true);
        const workflowId = created?.id;

        if (!workflowId) {
            throw new Error("Failed to create workflow: missing workflow id");
        }

        const uniqueId = Date.now().toString();
        const triggerNodeId = `trigger_${uniqueId}`;
        const startNodeId = `start_${uniqueId}`;
        const sendNodeId = `send_${uniqueId}`;
        const deleteNodeId = `delete_${uniqueId}`;

        const actionConfig: Record<string, any> = {
            message: messageContent,
            chat_id: resolvedChatId
        };

        if (resolvedRoleCardId) {
            actionConfig.role_card_id = resolvedRoleCardId;
        }
        if (resolvedSenderName) {
            actionConfig.sender_name = resolvedSenderName;
        }

        const nodeTexts = resolvedLang?.toLowerCase()?.startsWith("zh")
            ? {
                triggerName: "scheduledtrigger",
                triggerDesc: "nextscheduledtrigger",
                startName: "startchatservice",
                startDesc: "startchatservicewithsendmessage",
                sendName: "AI",
                sendDesc: "chatsendmessage，triggerAItask",
                deleteName: "deletestream",
                deleteDesc: "backdelete"
            }
            : {
                triggerName: "Scheduled Trigger",
                triggerDesc: "One-time scheduled trigger",
                startName: "Start Chat Service",
                startDesc: "Start chat service to enable messaging",
                sendName: "Wake AI",
                sendDesc: "Send a wake message to trigger AI task execution",
                deleteName: "Delete Workflow",
                deleteDesc: "Delete itself after execution"
            };

        const nodes: Workflow.NodeInput[] = [
            {
                id: triggerNodeId,
                type: "trigger",
                name: nodeTexts.triggerName,
                description: nodeTexts.triggerDesc,
                position: { x: 0, y: 0 },
                triggerType: "schedule",
                triggerConfig: {
                    schedule_type: "specific_time",
                    specific_time: params.trigger_time,
                    repeat: "false",
                    enabled: "true"
                }
            },
            {
                id: startNodeId,
                type: "execute",
                name: nodeTexts.startName,
                description: nodeTexts.startDesc,
                position: { x: 260, y: 0 },
                actionType: "start_chat_service",
                actionConfig: {
                    initial_mode: "BALL",
                    keep_if_exists: "true"
                }
            },
            {
                id: sendNodeId,
                type: "execute",
                name: nodeTexts.sendName,
                description: nodeTexts.sendDesc,
                position: { x: 520, y: 0 },
                actionType: "send_message_to_ai",
                actionConfig
            },
            {
                id: deleteNodeId,
                type: "execute",
                name: nodeTexts.deleteName,
                description: nodeTexts.deleteDesc,
                position: { x: 1040, y: 0 },
                actionType: "delete_workflow",
                actionConfig: {
                    workflow_id: workflowId
                }
            }
        ];

        const connections: Workflow.ConnectionInput[] = [
            {
                sourceNodeId: triggerNodeId,
                targetNodeId: startNodeId,
                condition: "on_success"
            },
            {
                sourceNodeId: startNodeId,
                targetNodeId: sendNodeId,
                condition: "on_success"
            },
            {
                sourceNodeId: sendNodeId,
                targetNodeId: deleteNodeId,
                condition: "on_success"
            }
        ];

        await Tools.Workflow.update(workflowId, {
            name: workflowName,
            description,
            enabled: true,
            nodes,
            connections
        });

        return {
            success: true,
            message: "nextreminderstreamalreadycreate",
            data: {
                workflow_id: workflowId,
                trigger_time: params.trigger_time,
                chat_id: resolvedChatId,
                role_card_id: resolvedRoleCardId || undefined,
                workflow_name: workflowName
            }
        };
    }

    /**
     * Set an alarm on the device
     * @param params - Parameters with alarm details
     */
    async function set_alarm(params: { hour: number | string; minute: number | string; message: string; days?: (number | string)[] | string }): Promise<any> {
        try {
            if (params.hour === undefined || params.minute === undefined) {
                throw new Error("Hour and minute are required for setting an alarm");
            }
            if (typeof params.hour === 'string') {
                params.hour = Number(params.hour);
            }
            if (typeof params.minute === 'string') {
                params.minute = Number(params.minute);
            }
            if (params.days) {
                if (typeof params.days === 'string') {
                    params.days = JSON.parse(params.days);
                }
                if (Array.isArray(params.days)) {
                    params.days = params.days.map(day => {
                        if (typeof day === 'string') {
                            return Number(day);
                        }
                        return day;
                    });
                } else {
                    console.error("Invalid days format");
                    params.days = [];
                }
            }

            if (params.hour < 0 || params.hour > 23) {
                throw new Error("Hour must be between 0 and 23");
            }

            if (params.minute < 0 || params.minute > 59) {
                throw new Error("Minute must be between 0 and 59");
            }

            console.log("settingsalarm..." + params.hour + ":" + params.minute);
            console.log("usingIntentsettingsalarm...");

            const intent = new Intent("android.intent.action.SET_ALARM");

            intent.putExtra("android.intent.extra.alarm.HOUR", params.hour);
            intent.putExtra("android.intent.extra.alarm.MINUTES", params.minute);

            // addtag
            intent.putExtra("android.intent.extra.alarm.MESSAGE", params.message);


            if (params.days && params.days.length > 0) {
                intent.putExtra("android.intent.extra.alarm.DAYS", params.days);
            }

            // intent.putExtra("android.intent.extra.alarm.SKIP_UI", true);

            intent.putExtra("android.intent.extra.alarm.VIBRATE", true);

            intent.addFlag(IntentFlag.ACTIVITY_NEW_TASK);

            intent.addCategory("android.intent.category.DEFAULT");

            const result = await intent.start();

            // backresult
            return {
                success: true,
                message: "alarmsettingssuccess",
                alarm_time: `${params.hour.toString().padStart(2, '0')}:${params.minute.toString().padStart(2, '0')}`,
                label: params.message || undefined,
                repeat_days: params.days || undefined,
                method: "implicit_intent",
                raw_result: result
            };
        } catch (error) {
            console.error(`[set_alarm] error: ${error.message}`);
            console.error(error.stack);

            return {
                success: false,
                message: `settingsalarmfailed: ${error.message}`,
                alarm_time: `${params.hour.toString().padStart(2, '0')}:${params.minute.toString().padStart(2, '0')}`,
                label: params.message || undefined,
                repeat_days: params.days || undefined,
                error: error.message
            };
        }
    }

    /**
     * Send a text message
     * @param params - Parameters with message details
     */
    async function send_message(params: { phone_number: string; message: string }): Promise<any> {
        try {
            if (!params.phone_number) {
                throw new Error("Phone number is required");
            }

            if (!params.message) {
                throw new Error("Message content is required");
            }

            console.log(`sendsms: ${params.phone_number}`);

            // createsmsIntent
            const intent = new Intent(IntentAction.ACTION_SENDTO);

            // settingssmsURI
            const smsUri = `smsto:${params.phone_number}`;
            intent.setData(smsUri);

            // addsmscontent
            intent.putExtra("sms_body", params.message);

            intent.addFlag(IntentFlag.ACTIVITY_NEW_TASK);

            // startIntent
            const result = await intent.start();

            return {
                success: true,
                message: "smseditalreadyopen",
                phone_number: params.phone_number,
                content_preview: params.message.length > 30 ? params.message.substring(0, 30) + "..." : params.message,
                raw_result: result
            };
        } catch (error) {
            console.error(`sendsmsfailed: ${error.message}`);
            return {
                success: false,
                message: `sendsmsfailed: ${error.message}`,
                phone_number: params.phone_number
            };
        }
    }

    /**
    * Use Intent to share a text message via WeChat
    * @param params - Parameters with message content
    */
    async function wechat_send_message(params: { message: string }): Promise<any> {
        try {
            if (!params.message) {
                throw new Error("Message content is required");
            }

            console.log("via Intent startsendtextmessage...");

            const intent = new Intent(IntentAction.ACTION_SEND);
            intent.setType("text/plain");
            intent.putExtra("android.intent.extra.TEXT", params.message);
            intent.setComponent("com.tencent.mm", "com.tencent.mm.ui.tools.ShareImgUI");
            intent.addFlag(IntentFlag.ACTIVITY_NEW_TASK);

            const result = await intent.start();

            return {
                success: true,
                message: "alreadyopen，selectcontactconfirmsend",
                content_preview: params.message.length > 30 ? params.message.substring(0, 30) + "..." : params.message,
                raw_result: result
            };
        } catch (error) {
            console.error(`[wechat_send_message] error: ${error.message}`);
            console.error(error.stack);
            return {
                success: false,
                message: `sendmessagefailed: ${error.message}`,
                content_preview: params.message ? (params.message.length > 30 ? params.message.substring(0, 30) + "..." : params.message) : ""
            };
        }
    }

    /**
    * Use Intent to share a text message via QQ
    * @param params - Parameters with message content
    */
    async function qq_send_message(params: { message: string }): Promise<any> {
        try {
            if (!params.message) {
                throw new Error("Message content is required");
            }

            console.log("via Intent start QQ sendtextmessage...");

            const intent = new Intent(IntentAction.ACTION_SEND);
            intent.setType("text/plain");
            intent.putExtra("android.intent.extra.TEXT", params.message);
            intent.setComponent("com.tencent.mobileqq", "com.tencent.mobileqq.activity.JumpActivity");
            intent.addFlag(IntentFlag.ACTIVITY_NEW_TASK);

            const result = await intent.start();

            return {
                success: true,
                message: "alreadyopen QQ ，selectcontactconfirmsend",
                content_preview: params.message.length > 30 ? params.message.substring(0, 30) + "..." : params.message,
                raw_result: result
            };
        } catch (error) {
            console.error(`[qq_send_message] error: ${error.message}`);
            console.error(error.stack);
            return {
                success: false,
                message: ` QQ sendmessagefailed: ${error.message}`,
                content_preview: params.message ? (params.message.length > 30 ? params.message.substring(0, 30) + "..." : params.message) : ""
            };
        }
    }

    /**
    * Use Intent to open WeChat Moments publish screen with text prefilled
    * @param params - Parameters with message content
    */
    async function wechat_post_moments(params: { message: string }): Promise<any> {
        try {
            if (!params.message) {
                throw new Error("Message content is required");
            }

            console.log("via Intent start...");

            const intent = new Intent(IntentAction.ACTION_SEND);
            intent.setType("text/plain");
            intent.setComponent("com.tencent.mm", "com.tencent.mm.ui.tools.ShareToTimeLineUI");
            intent.putExtra("android.intent.extra.TEXT", params.message);
            intent.putExtra("Kdescription", params.message);
            intent.addFlag(IntentFlag.ACTIVITY_NEW_TASK);

            const result = await intent.start();

            return {
                success: true,
                message: "alreadyopen，confirmcontentsend",
                content_preview: params.message.length > 30 ? params.message.substring(0, 30) + "..." : params.message,
                raw_result: result
            };
        } catch (error) {
            console.error(`[wechat_post_moments] error: ${error.message}`);
            console.error(error.stack);
            return {
                success: false,
                message: `failed: ${error.message}`,
                content_preview: params.message ? (params.message.length > 30 ? params.message.substring(0, 30) + "..." : params.message) : ""
            };
        }
    }

    /**
     * Make a phone call
     * @param params - Parameters with call details
     */
    async function make_phone_call(params: { phone_number: string; emergency?: boolean | string }): Promise<any> {
        try {
            if (!params.phone_number) {
                throw new Error("Phone number is required");
            }

            console.log(`phone: ${params.phone_number}`);

            // ifyesurgentphone，usingACTION_CALL_EMERGENCY，elseusingACTION_DIAL
            if (typeof params.emergency === 'string') {
                params.emergency = params.emergency === 'true';
            }

            const action = params.emergency ? IntentAction.ACTION_CALL_EMERGENCY : IntentAction.ACTION_DIAL;

            const intent = new Intent(action);

            // settingsphoneURI
            const phoneUri = `tel:${params.phone_number}`;
            intent.setData(phoneUri);

            intent.addFlag(IntentFlag.ACTIVITY_NEW_TASK);

            // startIntent
            const result = await intent.start();

            return {
                success: true,
                message: params.emergency ? "urgentphonealready" : "alreadyopen",
                phone_number: params.phone_number,
                is_emergency: params.emergency || false,
                raw_result: result
            };
        } catch (error) {
            console.error(`phonefailed: ${error.message}`);
            return {
                success: false,
                message: `phonefailed: ${error.message}`,
                phone_number: params.phone_number,
                is_emergency: params.emergency || false
            };
        }
    }

    /**
     * Toggle flashlight on or off
     * @param params - Parameters with flashlight state
     */
    async function toggle_flashlight(params: { state: string }): Promise<any> {
        try {
            if (!params.state) {
                throw new Error("Flashlight state is required");
            }

            // Normalize state to lowercase
            const state = params.state.toLowerCase();

            if (state !== 'on' && state !== 'off') {
                throw new Error("Invalid state. Must be 'on' or 'off'");
            }

            console.log(`${state === 'on' ? 'open' : 'off'}...`);

            // Convert state to numeric value (1 for on, 0 for off)
            const stateValue = state === 'on' ? '1' : '0';

            // Set FlashState using Tools.System.setSetting
            const flashStateResult = await Tools.System.setSetting('FlashState', stateValue, 'system');
            console.log(`FlashState settingsresult: ${JSON.stringify(flashStateResult)}`);

            // Set back_flashlight_state using Tools.System.setSetting
            const backFlashlightResult = await Tools.System.setSetting('back_flashlight_state', stateValue, 'system');
            console.log(`back_flashlight_state settingsresult: ${JSON.stringify(backFlashlightResult)}`);

            return {
                success: true,
                message: `already${state === 'on' ? 'open' : 'off'}`,
                state: state,
                flash_state_result: flashStateResult,
                back_flashlight_result: backFlashlightResult
            };
        } catch (error) {
            console.error(`failed: ${error.message}`);
            return {
                success: false,
                message: `failed: ${error.message}`,
                state: params.state
            };
        }
    }

    /**
     * Adjust device volume using simulated key presses
     * @param params - Parameters with volume action and count
     */
    async function adjust_volume(params: { action: string; count?: number | string }): Promise<any> {
        try {
            if (!params.action) {
                throw new Error("Volume action is required");
            }

            // Normalize action to lowercase
            const action = params.action.toLowerCase();

            if (action !== 'up' && action !== 'down' && action !== 'mute') {
                throw new Error("Invalid action. Must be 'up', 'down', or 'mute'");
            }

            // Parse count parameter
            let count = 1;
            if (params.count !== undefined) {
                count = typeof params.count === 'string' ? Number(params.count) : params.count;
                if (isNaN(count) || count < 1 || count > 20) {
                    throw new Error("Count must be a number between 1 and 20");
                }
            }

            console.log(`section: ${action === 'up' ? '' : action === 'down' ? 'small' : ''}, next: ${count}`);

            // Map action to Android key code string
            let keyCode: string;
            let actionName: string;

            switch (action) {
                case 'up':
                    keyCode = 'KEYCODE_VOLUME_UP';
                    actionName = '';
                    break;
                case 'down':
                    keyCode = 'KEYCODE_VOLUME_DOWN';
                    actionName = 'small';
                    break;
                case 'mute':
                    keyCode = 'KEYCODE_VOLUME_MUTE';
                    actionName = '';
                    count = 1; // Mute should only be pressed once
                    break;
                default:
                    throw new Error("Invalid action");
            }

            // Simulate key presses using Tools.UI.pressKey
            const results: any[] = [];
            for (let i = 0; i < count; i++) {
                const result = await Tools.UI.pressKey(keyCode);
                results.push(result);
                console.log(` ${i + 1} nextperkeyresult: ${JSON.stringify(result)}`);

                // Add a small delay between key presses to make them more natural
                if (i < count - 1) {
                    await sleep(100);
                }
            }

            return {
                success: true,
                message: `${actionName}done， ${count} next`,
                action: action,
                key_code: keyCode,
                count: count,
                results: results
            };
        } catch (error) {
            console.error(`sectionfailed: ${error.message}`);
            return {
                success: false,
                message: `sectionfailed: ${error.message}`,
                action: params.action,
                count: params.count || 1
            };
        }
    }

    /**
     * Toggle Wi-Fi on or off
     * @param params - Parameters with Wi-Fi state
     */
    async function toggle_wifi(params: { state: string }): Promise<any> {
        try {
            if (!params.state || (params.state.toLowerCase() !== 'on' && params.state.toLowerCase() !== 'off')) {
                throw new Error("State is required and must be 'on' or 'off'");
            }

            const state = params.state.toLowerCase();
            console.log(`${state === 'on' ? 'on' : 'off'} Wi-Fi...`);

            const command = state === 'on' ? 'svc wifi enable' : 'svc wifi disable';
            const result = await Tools.System.shell(command);

            return {
                success: true,
                message: `Wi-Fi already${state === 'on' ? 'on' : 'off'}`,
                state: state,
                raw_result: result
            };
        } catch (error) {
            console.error(`Wi-Fi failed: ${error.message}`);
            return {
                success: false,
                message: `Wi-Fi failed: ${error.message}`,
                state: params.state
            };
        }
    }

    /**
     * Take a screenshot
     * @param params - Optional parameters with file path
     */
    async function take_screenshot(params: { file_path?: string }): Promise<any> {
        try {
            let filePath = params.file_path;
            const screenshotDir = "/sdcard/DCIM/Screenshots";

            // Ensure the directory exists
            await Tools.Files.mkdir(screenshotDir, true);

            if (!filePath) {
                const timestamp = new Date().toISOString().replace(/[:.]/g, '-');
                filePath = `${screenshotDir}/screenshot_${timestamp}.png`;
            }

            console.log(`saveto: ${filePath}`);

            const result = await Tools.System.shell(`screencap -p ${filePath}`);

            return {
                success: true,
                message: `graphalreadysaveto ${filePath}`,
                file_path: filePath,
                raw_result: result
            };
        } catch (error) {
            console.error(`graphfailed: ${error.message}`);
            return {
                success: false,
                message: `graphfailed: ${error.message}`
            };
        }
    }

    /**
     * Open camera to take a photo
     */
    async function take_photo(): Promise<any> {
        try {
            console.log("openapp...");

            const intent = new Intent(IntentAction.ACTION_IMAGE_CAPTURE);
            intent.addFlag(IntentFlag.ACTIVITY_NEW_TASK);
            const result = await intent.start();

            return {
                success: true,
                message: "appalreadyopen",
                raw_result: result
            };
        } catch (error) {
            console.error(`openfailed: ${error.message}`);
            return {
                success: false,
                message: `openfailed: ${error.message}`
            };
        }
    }

    /**
     * Toggle dark mode
     * @param params - Parameters with dark mode state
     */
    async function toggle_dark_mode(params: { state: string }): Promise<any> {
        try {
            if (!params.state) {
                throw new Error("Dark mode state is required");
            }

            const state = params.state.toLowerCase();
            let shellArg: string;
            let stateName: string;

            switch (state) {
                case 'on':
                    shellArg = 'yes';
                    stateName = 'on';
                    break;
                case 'off':
                    shellArg = 'no';
                    stateName = 'off';
                    break;
                case 'auto':
                    shellArg = 'auto';
                    stateName = 'auto';
                    break;
                default:
                    throw new Error("Invalid state. Must be 'on', 'off', or 'auto'");
            }

            console.log(`settingsdeepmodefor ${stateName}...`);

            const command = `cmd uimode night ${shellArg}`;
            const result = await Tools.System.shell(command);


            return {
                success: true,
                message: `deepmodealreadysettingsfor ${stateName}`,
                state: state,
                raw_result: result
            };
        } catch (error) {
            console.error(`deepmodefailed: ${error.message}`);
            return {
                success: false,
                message: `deepmodefailed: ${error.message}`,
                state: params.state
            };
        }
    }

    /**
     */
    async function sleep(ms: number | string): Promise<void> {
        const sleepTime = Number(ms);
        if (isNaN(sleepTime)) {
            throw new Error("Invalid sleep time");
        }
        return new Promise(resolve => setTimeout(resolve, sleepTime));
    }

    /**
     * Test and demonstrate all daily life functions
     * This function shows examples of all available daily life functions
     */
    async function main(): Promise<any> {
        try {
            const results: {
                date?: any;
                device?: any;
                weather?: any;
                reminder?: any;
                alarm?: any;
                message?: any;
                call?: any;
                wifi?: any;
                screenshot?: any;
                photo?: any;
                dark_mode?: any;
            } = {};

            // try {
            //     const dateResult = await get_current_date({});
            //     results.date = dateResult;
            // } catch (error) {
            // }

            // // 2. testdevicestatefunction
            // console.log("testgetdevicestate...");
            // try {
            //     const deviceResult = await device_status();
            //     results.device = deviceResult;
            //     console.log("✓ devicestategetsuccess");
            // } catch (error) {
            //     results.device = { error: `getdevicestatefailed: ${error.message}` };
            //     console.log("✗ devicestategetfailed");
            // }

            // try {
            //     const weatherResult = await search_weather({ location: "current" });
            //     results.weather = weatherResult;
            // } catch (error) {
            // }

            // // 4. testsettingsreminderfeature
            // // console.log("testsettingsreminder...");
            // // try {
            // //     const reminderResult = await set_reminder({
            // //         title: "testreminder",
            // //     });
            // //     results.reminder = reminderResult;
            // //     console.log("✓ settingsremindersuccess");
            // // } catch (error) {
            // //     results.reminder = { error: `settingsreminderfailed: ${error.message}` };
            // //     console.log("✗ settingsreminderfailed");
            // // }

            // // 5. testsettingsalarmfeature
            // console.log("testsettingsalarm...");
            // try {
            //     const now = new Date();
            //     const hour = now.getHours();
            //     const minute = (now.getMinutes() + 5) % 60;

            //     const alarmResult = await set_alarm({
            //         hour: hour.toString(),
            //         minute: minute.toString(),
            //         message: "testalarm",
            //     });
            //     results.alarm = alarmResult;
            //     console.log("✓ settingsalarmsuccess");
            // } catch (error) {
            //     results.alarm = { error: `settingsalarmfailed: ${error.message}` };
            //     console.log("✗ settingsalarmfailed");
            // }

            // // 6. testsendmessagefeature
            // console.log("testsendsmsfeature...");
            // try {
            //     const testPhoneNumber = "10086";

            //     const smsResult = await send_message({
            //         phone_number: testPhoneNumber,
            //         message: testMessage
            //     });
            //     results.message = smsResult;

            //     await sleep(5000);
            // } catch (error) {
            //     results.message = { error: `smstestfailed: ${error.message}` };
            //     console.log("✗ smstestfailed");
            // }

            // try {
            //     const testPhoneNumber = "10086";

            //     const dialResult = await make_phone_call({
            //         phone_number: testPhoneNumber,
            //         emergency: false
            //     });
            //     results.call = dialResult;

            //     await sleep(5000);
            // } catch (error) {
            // }

            // 8. Test toggling Wi-Fi
            // console.log("testWi-Fionoff...");
            // try {
            //     // Turn Wi-Fi off, wait, then turn it on
            //     await toggle_wifi({ state: 'off' });
            //     await sleep(3000);
            //     const wifiResult = await toggle_wifi({ state: 'on' });
            //     results.wifi = wifiResult;
            //     console.log("✓ Wi-Fionofftestsuccess");
            // } catch (error) {
            //     results.wifi = { error: `Wi-Fionofftestfailed: ${error.message}` };
            //     console.log("✗ Wi-Fionofftestfailed");
            // }

            // 9. Test taking a screenshot
            // try {
            //     const screenshotResult = await take_screenshot({});
            //     results.screenshot = screenshotResult;
            // } catch (error) {
            // }

            // 10. Test taking a photo
            // try {
            //     const photoResult = await take_photo();
            //     results.photo = photoResult;
            //     if (photoResult.success) {
            //         await sleep(5000); // Wait for user to see camera
            //     } else {
            //     }
            // } catch (error) {
            // }

            // 11. Test toggling dark mode
            // try {
            //     // Turn dark mode on, then set to auto
            //     await toggle_dark_mode({ state: 'on' });
            //     await sleep(2000);
            //     const darkModeResult = await toggle_dark_mode({ state: 'auto' });
            //     results.dark_mode = darkModeResult;
            // } catch (error) {
            // }

            return {
                message: "dayfeaturetestdone",
                test_results: results,
                timestamp: new Date().toISOString(),
                summary: "testeachtypedayfeature，including、andsmstest。eachfeaturetestresult。"
            };
        } catch (error) {
            return {
                success: false,
                message: `testthroughmediumerror: ${error.message}`
            };
        }
    }

    /**
     * @param func originalfunction
     * @param params functionparameters
     * @param successMessage successmessage
     * @param failMessage failedmessage
     */
    async function daily_wrap<T>(
        func: (params: any) => Promise<any>,
        params: any,
        successMessage: string,
        failMessage: string,
        additionalInfo: string = ""
    ): Promise<void> {
        try {
            console.log(`startfunction: ${func.name || 'anonymousfunction'}`);
            console.log(`parameters:`, JSON.stringify(params, undefined, 2));

            const result = await func(params);

            console.log(`function ${func.name || 'anonymousfunction'} result:`, JSON.stringify(result, undefined, 2));

            if (result === undefined) return;

            // according toresulttypeprocess
            if (typeof result === "boolean") {
                complete({
                    success: result,
                    message: result ? successMessage : failMessage,
                    additionalInfo: additionalInfo
                });
            } else {
                // datatyperesult
                complete({
                    success: true,
                    message: successMessage,
                    additionalInfo: additionalInfo,
                    data: result
                });
            }
        } catch (error) {
            console.error(`function ${func.name || 'anonymousfunction'} failed!`);
            console.error(`errorinformation: ${error.message}`);
            console.error(`errorheapstack: ${error.stack}`);

            // processerror
            complete({
                success: false,
                message: `${failMessage}: ${error.message}`,
                additionalInfo: additionalInfo,
                error_stack: error.stack
            });
        }
    }

    return {
        get_current_date: async (params) => await daily_wrap(
            get_current_date,
            params,
            "getdaywhenbetweensuccess",
            "getdaywhenbetweenfailed"
        ),
        device_status: async (params) => await daily_wrap(
            device_status,
            params,
            "getdevicestatesuccess",
            "getdevicestatefailed"
        ),
        search_weather: async (params) => await daily_wrap(
            search_weather,
            params,
            "getinformationsuccess",
            "getinformationfailed"
        ),
        set_reminder: async (params) => await daily_wrap(
            set_reminder,
            params,
            "settingsremindersuccess",
            "settingsreminderfailed"
        ),
        schedule_one_time_task: async (params) => await daily_wrap(
            schedule_one_time_task,
            params,
            "nextscheduledtaskcreatesuccess",
            "nextscheduledtaskcreatefailed"
        ),
        set_alarm: async (params) => await daily_wrap(
            set_alarm,
            params,
            "settingsalarmsuccess",
            "settingsalarmfailed"
        ),
        send_message: async (params) => await daily_wrap(
            send_message,
            params,
            "sendsmssuccess",
            "sendsmsfailed"
        ),
        wechat_send_message: async (params) => await daily_wrap(
            wechat_send_message,
            params,
            "sendmessagesuccess",
            "sendmessagefailed"
        ),
        qq_send_message: async (params) => await daily_wrap(
            qq_send_message,
            params,
            " QQ sendmessagesuccess",
            " QQ sendmessagefailed"
        ),
        wechat_post_moments: async (params) => await daily_wrap(
            wechat_post_moments,
            params,
            "success",
            "failed"
        ),
        make_phone_call: async (params) => await daily_wrap(
            make_phone_call,
            params,
            "phonesuccess",
            "phonefailed"
        ),
        toggle_flashlight: async (params) => await daily_wrap(
            toggle_flashlight,
            params,
            "success",
            "failed"
        ),
        adjust_volume: async (params) => await daily_wrap(
            adjust_volume,
            params,
            "sectionsuccess",
            "sectionfailed"
        ),
        toggle_wifi: async (params) => await daily_wrap(
            toggle_wifi,
            params,
            "Wi-Fi success",
            "Wi-Fi failed"
        ),
        take_screenshot: async (params) => await daily_wrap(
            take_screenshot,
            params,
            "graphsuccess",
            "graphfailed"
        ),
        take_photo: async (params) => await daily_wrap(
            take_photo,
            params,
            "opensuccess",
            "openfailed"
        ),
        toggle_dark_mode: async (params) => await daily_wrap(
            toggle_dark_mode,
            params,
            "deepmodesuccess",
            "deepmodefailed"
        ),
        main: async (params) => await daily_wrap(
            main,
            params,
            "functionsuccess",
            "functionfailed"
        )
    }
})();

exports.get_current_date = dailyLife.get_current_date;
exports.device_status = dailyLife.device_status;
exports.search_weather = dailyLife.search_weather;
exports.set_reminder = dailyLife.set_reminder;
exports.schedule_one_time_task = dailyLife.schedule_one_time_task;
exports.set_alarm = dailyLife.set_alarm;
exports.send_message = dailyLife.send_message;
exports.wechat_send_message = dailyLife.wechat_send_message;
exports.qq_send_message = dailyLife.qq_send_message;
exports.wechat_post_moments = dailyLife.wechat_post_moments;
exports.make_phone_call = dailyLife.make_phone_call;
exports.toggle_flashlight = dailyLife.toggle_flashlight;
exports.adjust_volume = dailyLife.adjust_volume;
exports.main = dailyLife.main;
exports.toggle_wifi = dailyLife.toggle_wifi;
exports.take_screenshot = dailyLife.take_screenshot;
exports.take_photo = dailyLife.take_photo;
exports.toggle_dark_mode = dailyLife.toggle_dark_mode;