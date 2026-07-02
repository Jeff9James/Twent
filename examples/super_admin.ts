/*
METADATA
{
    "name": "super_admin",
    "description": { "zh": "leveladmintool，commandandShellhighlevelfeature。terminaltoolinUbuntuenvironmentmedium（alreadycorrectsdcardandstorage），shelltoolviaShizuku/RootAndroidsystemcommand。needwantintolevelsystemandcommand。", "en": "Super admin toolkit providing advanced terminal and shell capabilities. The terminal tool runs in an Ubuntu environment (with sdcard/storage mounted). The shell tool executes Android system commands directly via Shizuku/Root. Useful for low-level system administration and CLI operations." },
    "enabledByDefault": true,
    "tools": [
        {
            "name": "terminal",
            "description": { "zh": "inUbuntuenvironmentmediumcommandoutputresult。environment：completeUbuntusystem，alreadycorrectsdcardandstoragedirectory，canAndroidstoragenullbetween。willautodirectorycontext。note：notsupportcommand，needwantcommand（e.g.apt install）when，using-yetc.parameterswithblocking。", "en": "Execute commands in an Ubuntu environment and collect output. Environment: full Ubuntu system with sdcard/storage mounted, allowing access to Android storage. Automatically preserves working-directory context. Note: interactive commands are not supported; when running commands that require prompts (e.g. apt install), use flags like -y to avoid blocking." },
            "parameters": [
                {
                    "name": "command",
                    "description": { "zh": "wantcommand", "en": "Command to execute." },
                    "type": "string",
                    "required": true
                },
                {
                    "name": "background",
                    "description": { "zh": "yesnoinbackcommand,\"true\" backi.e.back,startserviceetc.longwhenbetweentask（AI notwilltothiscommandoutputresult），\"false\" ornotfrontwaitbackcommandresult", "en": "Run command in background. 'true' runs in background and returns immediately (good for long-running tasks like servers; AI will not receive output). 'false' or omitted runs in foreground and returns the command result." },
                    "type": "string",
                    "required": false
                },
                {
                    "name": "timeoutMs",
                    "description": { "zh": "optionaltimeoutwhenbetween（）", "en": "Optional timeout in milliseconds." },
                    "type": "string",
                    "required": false
                }
            ]
        },
        {
            "name": "shell",
            "description": { "zh": "viaShizuku/RootpermissioninAndroidsystemmediumShellcommand。environment：Androidsystem，systemlevelpermission，used forneedwantAndroidsystemlevel（e.g.pm、ametc.systemcommand）。", "en": "Execute shell commands directly on Android with Shizuku/Root. Environment: direct Android system access with system-level privileges, suitable for low-level commands such as pm/am." },
            "parameters": [
                {
                    "name": "command",
                    "description": { "zh": "wantShellcommand", "en": "Shell command to execute." },
                    "type": "string",
                    "required": true
                }
            ]
        }
    ]
}
*/

const superAdmin = (function () {
    /**
     */
    async function terminal(params: { command: string, background?: string, timeoutMs?: string }): Promise<any> {
        try {
            if (!params.command) {
                throw new Error("commandnotcanfornull");
            }

            const command = params.command;
            const background = params.background;
            const timeoutMs = params.timeoutMs;

            console.log(`command: ${command}`);

            const timeout = timeoutMs ? parseInt(timeoutMs, 10) : undefined;

            const isBackground = background === "true";

            if (isBackground) {
                const session = await Tools.System.terminal.create(`super_admin_background_${Date.now()}`);
                const sessionId = session.sessionId;

                (async () => {
                    try {
                        await Tools.System.terminal.exec(sessionId, command);
                    } catch (error) {
                        console.error(`[terminal/background] error: ${error.message}`);
                        console.error(error.stack);
                    }
                })();

                return {
                    command: command,
                    background: true,
                    sessionId: sessionId,
                    started: true
                };
            }

            const session = await Tools.System.terminal.create("super_admin_default_session");
            const sessionId = session.sessionId;

            const result = await Tools.System.terminal.exec(sessionId, command);

            return {
                command: command,
                output: result.output,
                exitCode: result.exitCode,
                sessionId: result.sessionId,
                context_preserved: true // thiscommanddirectorycontext
            };
        } catch (error) {
            console.error(`[terminal] error: ${error.message}`);
            console.error(error.stack);

            throw error;
        }
    }

    /**
     */
    async function shell(params: { command: string }): Promise<any> {
        try {
            if (!params.command) {
                throw new Error("commandnotcanfornull");
            }
            const command = params.command;

            console.log(`Shellcommand: ${command}`);

            const result = await Tools.System.shell(`${command}`);

            return {
                command: command,
                output: result.output,
                exitCode: result.exitCode
            };
        } catch (error) {
            console.error(`[shell] error: ${error.message}`);
            console.error(error.stack);

            throw error;
        }
    }

    return {
        terminal,
        shell
    };
})();

exports.terminal = superAdmin.terminal;
exports.shell = superAdmin.shell; 