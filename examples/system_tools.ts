/* METADATA
{
    "name": "system_tools",
    "description": {
        "zh": "systemleveltool，includingsettings、appinstalluninstallandstart、notifyget、service、deviceinformation，withand Intent/。",
        "en": "System-level operations: settings management, app install/uninstall & launch, notification retrieval, location services, device info queries, plus Intent/broadcast execution."
    },
    "enabledByDefault": true,
    "tools": [
        {
            "name": "get_system_setting",
            "description": { "zh": "getsystemsettingsvalue。needwantuserauthorize。", "en": "Get the value of a system setting. Requires user authorization." },
            "parameters": [
                { "name": "setting", "description": { "zh": "settingsname", "en": "Setting key/name" }, "type": "string", "required": true },
                { "name": "namespace", "description": { "zh": "nullbetween：system/secure/global，defaultsystem", "en": "Namespace: system/secure/global (default: system)" }, "type": "string", "required": false }
            ]
        },
        {
            "name": "modify_system_setting",
            "description": { "zh": "systemsettingsvalue。needwantuserauthorize。", "en": "Modify the value of a system setting. Requires user authorization." },
            "parameters": [
                { "name": "setting", "description": { "zh": "settingsname", "en": "Setting key/name" }, "type": "string", "required": true },
                { "name": "value", "description": { "zh": "settingsvalue", "en": "Setting value" }, "type": "string", "required": true },
                { "name": "namespace", "description": { "zh": "nullbetween：system/secure/global，defaultsystem", "en": "Namespace: system/secure/global (default: system)" }, "type": "string", "required": false }
            ]
        },
        {
            "name": "install_app",
            "description": { "zh": "installappprogram。needwantuserauthorize。", "en": "Install an app. Requires user authorization." },
            "parameters": [
                { "name": "path", "description": { "zh": "APKfile path", "en": "APK file path" }, "type": "string", "required": true }
            ]
        },
        {
            "name": "uninstall_app",
            "description": { "zh": "uninstallappprogram。needwantuserauthorize。", "en": "Uninstall an app. Requires user authorization." },
            "parameters": [
                { "name": "package_name", "description": { "zh": "app", "en": "App package name" }, "type": "string", "required": true },
                { "name": "keep_data", "description": { "zh": "yesnodata，defaultfalse", "en": "Whether to keep app data (default: false)" }, "type": "boolean", "required": false }
            ]
        },
        {
            "name": "list_installed_apps",
            "description": { "zh": "getinstalledappprogramlist。needwantuserauthorize。", "en": "List installed apps. Requires user authorization." },
            "parameters": [
                { "name": "include_system_apps", "description": { "zh": "yesnoincludingsystemapp，defaultfalse", "en": "Whether to include system apps (default: false)" }, "type": "boolean", "required": false }
            ]
        },
        {
            "name": "start_app",
            "description": { "zh": "startappprogram。needwantuserauthorize。", "en": "Launch an app. Requires user authorization." },
            "parameters": [
                { "name": "package_name", "description": { "zh": "app", "en": "App package name" }, "type": "string", "required": true },
                { "name": "activity", "description": { "zh": "optionalname", "en": "Optional activity name" }, "type": "string", "required": false }
            ]
        },
        {
            "name": "stop_app",
            "description": { "zh": "stopcurrentlyappprogram。needwantuserauthorize。", "en": "Force stop a running app. Requires user authorization." },
            "parameters": [
                { "name": "package_name", "description": { "zh": "app", "en": "App package name" }, "type": "string", "required": true }
            ]
        },
        {
            "name": "send_broadcast",
            "description": { "zh": "send（Broadcast Intent）。needwantuserauthorize。", "en": "Send a broadcast (Broadcast Intent). Requires user authorization." },
            "parameters": [
                { "name": "action", "description": { "zh": "Intent action，e.g. android.intent.action.VIEW", "en": "Intent action, e.g. android.intent.action.VIEW" }, "type": "string", "required": true },
                { "name": "package_name", "description": { "zh": "optional：", "en": "Optional: restrict target package" }, "type": "string", "required": false },
                { "name": "component", "description": { "zh": "optional：component package/class，atpackage_name", "en": "Optional: component package/class, takes priority over package_name" }, "type": "string", "required": false },
                { "name": "uri", "description": { "zh": "optional：data uri", "en": "Optional: data uri" }, "type": "string", "required": false },
                { "name": "extras", "description": { "zh": "optional：extras（object，canused for）", "en": "Optional: extras (object for parameters)" }, "type": "object", "required": false }
            ]
        },
        {
            "name": "execute_intent",
            "description": { "zh": " Intent（Activity/Service/Broadcast），support extras 。needwantuserauthorize。", "en": "Execute an Intent (Activity/Service/Broadcast) with extras parameters. Requires user authorization." },
            "parameters": [
                { "name": "type", "description": { "zh": "type：activity/broadcast/service，defaultactivity", "en": "Type: activity/broadcast/service (default: activity)" }, "type": "string", "required": false },
                { "name": "action", "description": { "zh": "Intent action（action or component missingrequired）", "en": "Intent action (either action or component is required)" }, "type": "string", "required": false },
                { "name": "package_name", "description": { "zh": "optional：", "en": "Optional: package name" }, "type": "string", "required": false },
                { "name": "component", "description": { "zh": "optional：component package/class", "en": "Optional: component package/class" }, "type": "string", "required": false },
                { "name": "uri", "description": { "zh": "optional：data uri", "en": "Optional: data uri" }, "type": "string", "required": false },
                { "name": "flags", "description": { "zh": "optional：flags（orJSONarraystring）", "en": "Optional: flags (integer or JSON array string)" }, "type": "string", "required": false },
                { "name": "extras", "description": { "zh": "optional：extras（object，canused for）", "en": "Optional: extras (object for parameters)" }, "type": "object", "required": false }
            ]
        },
        {
            "name": "get_notifications",
            "description": { "zh": "getdevicenotifycontent。", "en": "Retrieve device notifications." },
            "parameters": [
                { "name": "limit", "description": { "zh": "mostlargebackitem，default10", "en": "Max number of entries to return (default: 10)" }, "type": "number", "required": false },
                { "name": "include_ongoing", "description": { "zh": "yesnoincludingnotify，defaultfalse", "en": "Whether to include ongoing notifications (default: false)" }, "type": "boolean", "required": false }
            ]
        },
        {
            "name": "get_device_location",
            "description": { "zh": "getdevicecurrentinformation。", "en": "Get current device location." },
            "parameters": [
                { "name": "high_accuracy", "description": { "zh": "yesnousinghighmode，defaultfalse", "en": "Use high accuracy mode (default: false)" }, "type": "boolean", "required": false },
                { "name": "timeout", "description": { "zh": "timeoutwhenbetween（），default10", "en": "Timeout in seconds (default: 10)" }, "type": "number", "required": false }
            ]
        },
        {
            "name": "get_device_info",
            "description": { "zh": "getdetaileddeviceinformation，including、systemversion、memory、storage、stateetc.。", "en": "Get detailed device information, including model, OS version, memory, storage, network status, etc." },
            "parameters": []
        }
    ]
}
*/

const SystemTools = (function () {

    interface ToolResponse {
        success: boolean;
        message: string;
        data?: any;
    }

    async function get_system_setting(params: { setting: string, namespace?: string }): Promise<ToolResponse> {
        const result = await Tools.System.getSetting(params.setting, params.namespace || 'system');
        return { success: true, message: 'successgetsystemsettings', data: result };
    }

    async function modify_system_setting(params: { setting: string, value: string, namespace?: string }): Promise<ToolResponse> {
        const result = await Tools.System.setSetting(params.setting, params.value, params.namespace || 'system');
        const success = result && result.value === params.value;
        return { success: success, message: success ? 'successsystemsettings' : 'systemsettingsfailed', data: result };
    }

    async function install_app(params: { path: string }): Promise<ToolResponse> {
        const result = await Tools.System.installApp(params.path);
        return { success: result.success, message: result.success ? 'appinstallsuccess' : 'appinstallfailed', data: result };
    }

    async function uninstall_app(params: { package_name: string, keep_data?: boolean }): Promise<ToolResponse> {
        const result = await Tools.System.uninstallApp(params.package_name);
        return { success: result.success, message: result.success ? 'appuninstallsuccess' : 'appuninstallfailed', data: result };
    }

    async function list_installed_apps(params: { include_system_apps?: boolean }): Promise<ToolResponse> {
        const result = await Tools.System.listApps(params.include_system_apps || false);
        return { success: true, message: 'successgetapplist', data: result };
    }

    async function start_app(params: { package_name: string, activity?: string }): Promise<ToolResponse> {
        const result = await Tools.System.startApp(params.package_name, params.activity);
        return { success: result.success, message: result.success ? 'appstartsuccess' : 'appstartfailed', data: result };
    }

    async function stop_app(params: { package_name: string }): Promise<ToolResponse> {
        const result = await Tools.System.stopApp(params.package_name);
        return { success: result.success, message: result.success ? 'appstopsuccess' : 'appstopfailed', data: result };
    }

    async function send_broadcast(params: { action: string, package_name?: string, component?: string, uri?: string, extras?: any, extra_key?: string, extra_value?: string, extra_key2?: string, extra_value2?: string }): Promise<ToolResponse> {
        const result = await Tools.System.sendBroadcast({
            action: params.action,
            uri: params.uri,
            package: params.package_name,
            component: params.component,
            extras: params.extras,
            extra_key: params.extra_key,
            extra_value: params.extra_value,
            extra_key2: params.extra_key2,
            extra_value2: params.extra_value2
        });
        return { success: true, message: 'sendsuccess', data: result };
    }

    async function execute_intent(params: { type?: 'activity' | 'broadcast' | 'service' | string, action?: string, uri?: string, package_name?: string, component?: string, flags?: number | number[] | string, extras?: any }): Promise<ToolResponse> {
        const flags = Array.isArray(params.flags) ? JSON.stringify(params.flags) : params.flags;
        const result = await Tools.System.intent({
            action: params.action,
            uri: params.uri,
            package: params.package_name,
            component: params.component,
            flags: flags as any,
            extras: params.extras,
            type: (params.type as any) || 'activity'
        });
        return { success: true, message: 'Intent success', data: result };
    }

    async function get_notifications(params: { limit?: number, include_ongoing?: boolean }): Promise<ToolResponse> {
        const result = await Tools.System.getNotifications(params.limit || 10, params.include_ongoing || false);
        return { success: true, message: 'successgetnotify', data: result };
    }

    async function get_device_location(params: { high_accuracy?: boolean, timeout?: number }): Promise<ToolResponse> {
        const result = await Tools.System.getLocation(params.high_accuracy || false, params.timeout || 10);
        return { success: true, message: 'successgetinformation', data: result };
    }

    async function get_device_info(params: {}): Promise<ToolResponse> {
        const result = await Tools.System.getDeviceInfo();
        return { success: true, message: 'successgetdeviceinformation', data: result };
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
        console.log("=== System Tools allteststart ===\n");
        const results: any[] = [];

        try {
            // 1. test get_device_info（newtool）
            console.log("1. test get_device_info...");
            try {
                const deviceInfoResult = await get_device_info({});
                results.push({ tool: 'get_device_info', result: deviceInfoResult });
                console.log("✓ get_device_info testdone");
                if (deviceInfoResult.data) {
                    console.log(`  deviceinformation: ${JSON.stringify(deviceInfoResult.data).substring(0, 100)}...`);
                }
                console.log();
            } catch (error: any) {
                console.log("⚠ get_device_info testfailed:", error.message, "\n");
                results.push({ tool: 'get_device_info', result: { success: false, message: error.message } });
            }

            // 2. test get_notifications
            console.log("2. test get_notifications...");
            try {
                const notificationsResult = await get_notifications({ limit: 5, include_ongoing: false });
                results.push({ tool: 'get_notifications', result: notificationsResult });
                console.log("✓ get_notifications testdone");
                if (notificationsResult.data) {
                    console.log(`  getto ${notificationsResult.data.length || 0} itemnotify`);
                }
                console.log();
            } catch (error: any) {
                console.log("⚠ get_notifications testfailed:", error.message, "\n");
                results.push({ tool: 'get_notifications', result: { success: false, message: error.message } });
            }

            // 3. test get_device_location
            console.log("3. test get_device_location...");
            try {
                const locationResult = await get_device_location({ high_accuracy: false, timeout: 5 });
                results.push({ tool: 'get_device_location', result: locationResult });
                console.log("✓ get_device_location testdone");
                if (locationResult.data) {
                    console.log(`  : ${JSON.stringify(locationResult.data)}`);
                }
                console.log();
            } catch (error: any) {
                console.log("⚠ get_device_location testfailed（cancanneedwantpermission）:", error.message, "\n");
                results.push({ tool: 'get_device_location', result: { success: false, message: error.message } });
            }

            // 4. test list_installed_apps
            console.log("4. test list_installed_apps...");
            try {
                const appsResult = await list_installed_apps({ include_system_apps: false });
                results.push({ tool: 'list_installed_apps', result: appsResult });
                console.log("✓ list_installed_apps testdone");
                if (appsResult.data) {
                    console.log(`  installedapp: ${appsResult.data.length || 0}`);
                }
                console.log();
            } catch (error: any) {
                console.log("⚠ list_installed_apps testfailed（cancanneedwantuserauthorize）:", error.message, "\n");
                results.push({ tool: 'list_installed_apps', result: { success: false, message: error.message } });
            }

            console.log("5. test get_system_setting...");
            try {
                const settingResult = await get_system_setting({ setting: 'screen_brightness', namespace: 'system' });
                results.push({ tool: 'get_system_setting', result: settingResult });
                console.log("✓ get_system_setting testdone");
                if (settingResult.data) {
                    console.log(`  screen_brightness = ${settingResult.data.value || settingResult.data}`);
                }
                console.log();
            } catch (error: any) {
                console.log("⚠ get_system_setting testfailed:", error.message, "\n");
                results.push({ tool: 'get_system_setting', result: { success: false, message: error.message } });
            }

            console.log("6-10. skip/needwantspecialpermissiontooltest:");
            console.log("  ⊘ modify_system_setting - needwantWRITE_SETTINGSpermission，willsystemsettings");
            console.log("  ⊘ install_app - needwantINSTALL_PACKAGESpermission");
            console.log("  ⊘ uninstall_app - needwantDELETE_PACKAGESpermission");
            console.log("  ⊘ start_app - needwantapp，cancanwillstartapp");
            console.log("  ⊘ stop_app - needwantKILL_BACKGROUND_PROCESSESpermission\n");

            results.push({ tool: 'modify_system_setting', result: { success: null, message: 'untested（system）' } });
            results.push({ tool: 'install_app', result: { success: null, message: 'untested（needwantAPKfile）' } });
            results.push({ tool: 'uninstall_app', result: { success: null, message: 'untested（uninstallapp）' } });
            results.push({ tool: 'start_app', result: { success: null, message: 'untested（startapp）' } });
            results.push({ tool: 'stop_app', result: { success: null, message: 'untested（stopapp）' } });

            console.log("=== System Tools testdone ===\n");
            console.log("testresult:");
            results.forEach((r, i) => {
                const status = r.result.success === true ? '✓' : r.result.success === false ? '✗' : '⊘';
                console.log(`${i + 1}. ${status} ${r.tool}: ${r.result.message}`);
            });

            const successCount = results.filter(r => r.result.success === true).length;
            const failCount = results.filter(r => r.result.success === false).length;
            const skipCount = results.filter(r => r.result.success === null).length;

            console.log(`\n: ${successCount} success, ${failCount} failed, ${skipCount} skip`);

            complete({
                success: true,
                message: "systemtoolalltestdone",
                data: {
                    results,
                    summary: {
                        total: results.length,
                        success: successCount,
                        failed: failCount,
                        skipped: skipCount
                    }
                }
            });
        } catch (error: any) {
            console.error("testthroughmediumerror:", error);
            complete({
                success: false,
                message: `testfailed: ${error.message}`,
                data: results
            });
        }
    }

    return {
        get_system_setting: (params: { setting: string, namespace?: string }) => wrapToolExecution(get_system_setting, params),
        modify_system_setting: (params: { setting: string, value: string, namespace?: string }) => wrapToolExecution(modify_system_setting, params),
        install_app: (params: { path: string }) => wrapToolExecution(install_app, params),
        uninstall_app: (params: { package_name: string, keep_data?: boolean }) => wrapToolExecution(uninstall_app, params),
        list_installed_apps: (params: { include_system_apps?: boolean }) => wrapToolExecution(list_installed_apps, params),
        start_app: (params: { package_name: string, activity?: string }) => wrapToolExecution(start_app, params),
        stop_app: (params: { package_name: string }) => wrapToolExecution(stop_app, params),
        send_broadcast: (params: { action: string, package_name?: string, component?: string, uri?: string, extras?: any }) => wrapToolExecution(send_broadcast, params),
        execute_intent: (params: { type?: 'activity' | 'broadcast' | 'service' | string, action?: string, uri?: string, package_name?: string, component?: string, flags?: number | number[] | string, extras?: any }) => wrapToolExecution(execute_intent, params),
        get_notifications: (params: { limit?: number, include_ongoing?: boolean }) => wrapToolExecution(get_notifications, params),
        get_device_location: (params: { high_accuracy?: boolean, timeout?: number }) => wrapToolExecution(get_device_location, params),
        get_device_info: (params: {}) => wrapToolExecution(get_device_info, params),
        main,
    };
})();

exports.get_system_setting = SystemTools.get_system_setting;
exports.modify_system_setting = SystemTools.modify_system_setting;
exports.install_app = SystemTools.install_app;
exports.uninstall_app = SystemTools.uninstall_app;
exports.list_installed_apps = SystemTools.list_installed_apps;
exports.start_app = SystemTools.start_app;
exports.stop_app = SystemTools.stop_app;
exports.send_broadcast = SystemTools.send_broadcast;
exports.execute_intent = SystemTools.execute_intent;
exports.get_notifications = SystemTools.get_notifications;
exports.get_device_location = SystemTools.get_device_location;
exports.get_device_info = SystemTools.get_device_info;
exports.main = SystemTools.main;
