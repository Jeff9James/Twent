# API document: `system.d.ts`

documentdetailedintroduction `system.d.ts` filemedium API， API in `Tools.System` nullbetweendown，anddevicesystemleveleachtypefeature。


`Tools.System` nullbetweenyeslevelsystem，fromsimplesimplethreadtocomplexcomplexapp、settingswithanddeviceinformationetc.feature。

---


### `sleep(milliseconds: string | number): Promise<SleepResultData>`

pausescript。yesscriptsection、waitasynchronous（e.g.UIupdate）doneoffkeyfunction。

- **`milliseconds`**: wantpausewhenbetween，simplefor。

### `getSetting(setting: string, namespace?: string): Promise<SystemSettingData>`

Android systemsettingsvalue。

- **`setting`**: wantsettingsitemkey。
- **`namespace`**: **optional**。settingsitemnullbetween，canwithyes `'system'`, `'secure'`, or `'global'`。

### `setSetting(setting: string, value: string, namespace?: string): Promise<SystemSettingData>`

Android systemsettingsvalue。

- **`setting`**: wantsettingsitemkey。
-   **`value`**: wantsettingsnewvalue。
- **`namespace`**: **optional**。settingsitemnullbetween。

### `getDeviceInfo(): Promise<DeviceInfoResultData>`

getaboutdevicedetailedinformation，including、Androidversion、、memory、storagenullbetween、stateetc.。

### `startApp(packageName: string, activity?: string): Promise<AppOperationData>`

startappprogram。

- **`packageName`**: wantstartapp (e.g., `'com.bilibili.app.in'`)。
- **`activity`**: **optional**。wantstart Activity。if，startapp Activity。

### `stopApp(packageName: string): Promise<AppOperationData>`

stopcurrentlyappprogram。

- **`packageName`**: wantstopapp。

### `listApps(includeSystem?: boolean): Promise<AppListData>`

outdeviceupinstallappprogram。

-   **`includeSystem`**: **optional** (defaults to `false`)。yesnoinlistmediumincludingsystemapp。

### `getNotifications(limit?: number, includeOngoing?: boolean): Promise<NotificationData>`

getdevicestatemediumnotify。

- **`limit`**: **optional** (defaults to 10)。backnotifyup。
- **`includeOngoing`**: **optional** (defaults to `false`)。yesnoincludingcurrentlyinto（notcanclear）notify。

### `getLocation(highAccuracy?: boolean, timeout?: number): Promise<LocationData>`

getdevicecurrentinformation。

- **`highAccuracy`**: **optional** (defaults to `false`)。yesnorequesthighdata（cancanwillmore）。
- **`timeout`**: **optional** (defaults to 10)。gettimeoutwhenbetween，simplefor。

### `shell(command: string): Promise<ADBResultData>`

shell command (throughneedwant root permissiononlycan)。

- **`command`**: want shell commandstring。

### `intent(options: object): Promise<IntentResultData>`

send Android Intent。yeslargefeature，canwithused forstart Activity、send、startserviceetc.。

- **`options`**: configurationobject，canwithincluding `action`, `uri`, `package`, `component`, `flags`, `extras`, `type` etc.field。

### `terminal(command: string, sessionId?: string, timeoutMs?: number): Promise<TerminalCommandResultData>`

insessionmediumcommandbackitsoutput。pairatneedwantsessionorlongwhenbetweencommand。

- **`command`**: wantcommand。
- **`sessionId`**: **optional**。used forinsessionmediumcommand。
- **`timeoutMs`**: **optional**。commandtimeoutwhenbetween。

**：startBwait5**
```typescript
async function launchBilibili() {
    try {
console.log("currentlystartB...");
        const startResult = await Tools.System.startApp("com.bilibili.app.in");

        if (startResult.success) {
console.log("Bstartsuccess，wait5...");
            await Tools.System.sleep(5000);
            console.log("waitendend。");
complete({ success: true, message: "Balreadysuccessstartwait5。" });
        } else {
complete({ success: false, message: `startBfailed: ${startResult.details}` });
        }
    } catch (error) {
complete({ success: false, message: `whenerror: ${error.message}` });
    }
}
``` 