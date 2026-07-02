# API document: `android.d.ts`

documentdetailedintroduction `android.d.ts` filemediumand Android systemlevel API。toolpairdevice、systemsettings、itemwithandappbetweenthrough（Intents）largecapability。


thismoduleviaglobal `Android` classinstancefeature，simultaneouslyalsomanyindependentclass（e.g. `PackageManager`, `DeviceController` etc.），withatusing。

- **`Android`**: Android relatedfeature。
- **`PackageManager`**: appinstall、uninstallandinformation。
- **`DeviceController`**: deviceitem，e.g.、、Wi-Fi etc.。
- **`SystemManager`**: systempropertyandsettings。
- **`Intent`**: largeappbetweenthrough，used forstart Activity、sendetc.。
- **`ContentProvider`**: used forenddata。

---


### `Android` class

yesand Android systemwant。

**property:**

- `packageManager: PackageManager`: used forapp `PackageManager` instance。
- `systemManager: SystemManager`: used forsystem `SystemManager` instance。
- `deviceController: DeviceController`: used fordevice `DeviceController` instance。

**method:**

- `createIntent(action?: string): Intent`: createnew `Intent` object。
- `createContentProvider(uri: string): ContentProvider`: createnew `ContentProvider` 。

---

### `PackageManager` class

and Android managermethod，used fordeviceupappprogram。

**method:**

- `install(apkPath: string, replaceExisting?: boolean): Promise<string>`: install APK app。
- `uninstall(packageName: string, keepData?: boolean): Promise<string>`: uninstallapp。
- `getInfo(packageName: string): Promise<object>`: getappdetailedinformation，includingversion、permission、Activity etc.。
- `getList(includeSystem?: boolean): Promise<string[]>`: getinstalledapplist。
- `clearData(packageName: string): Promise<string>`: clearappuserdataandcache。
- `isInstalled(packageName: string): Promise<boolean>`: checkappyesnoinstalled。

---

### `DeviceController` class

pairdeviceitemandstate。

**method:**

- `takeScreenshot(outputPath: string): Promise<string>`: currentsavetopath。
- `recordScreen(...)`: 。
- `setBrightness(brightness: number): Promise<string>`: settingsbright (0-255)。
- `setVolume(stream: 'music' | 'call' | ..., volume: number): Promise<string>`: settingsaudiostream。
- `setAirplaneMode(enable: boolean): Promise<string>`: onoroffmode。
- `setWiFi(enable: boolean): Promise<string>`: onoroff Wi-Fi。
- `setBluetooth(enable: boolean): Promise<string>`: onoroffblue。
- `lock(): Promise<string>`: lockdevice。
- `unlock(): Promise<string>`: unlockdevice（onlyinnonesafewhenvalid）。
- `reboot(mode?: string): Promise<string>`: restartdevice（caninto `recovery` or `bootloader` mode）。

---

### `SystemManager` class

used forand Android systemlevelpropertyandsettings。

**method:**

- `getProperty(prop: string): Promise<string>`: getsystempropertyvalue。
- `setProperty(prop: string, value: string): Promise<string>`: settingssystempropertyvalue。
- `getAllProperties(): Promise<object>`: getsystemproperty。
- `getSetting(namespace: 'system' | 'secure' | 'global', key: string): Promise<string>`: fromnullbetweengetsystemsettings。
- `setSetting(namespace: 'system' | 'secure' | 'global', key: string, value: string): Promise<string>`: systemsettings。
- `listSettings(namespace: 'system' | 'secure' | 'global'): Promise<object>`: outnullbetweendownsettings。
- `getScreenInfo(): Promise<object>`: getinformation，includingand。

---

### `Intent` class

Android `Intent` object，yesappbetweenthrough。youcanwithitstartapp（Activity）、sendsystemorstartbackservice。

**method:**

-   `setAction(action: string | IntentAction): Intent`: settings Intent action，e.g. `IntentAction.ACTION_VIEW`。
- `setPackage(packageName: string): Intent`: this Intent app。
- `setComponent(packageName: string, component: string): Intent`: correctprocessthis Intent component（e.g. `com.android.settings/.Settings`）。
- `setData(uri: string): Intent`: settings Intent offdata URI，e.g.URLorfile path。
- `addCategory(category: string | IntentCategory): Intent`: addclass，e.g. `IntentCategory.CATEGORY_LAUNCHER`。
- `addFlag(flag: IntentFlag | string): Intent`: add Intent for，e.g. `IntentFlag.ACTIVITY_NEW_TASK`。
- `putExtra(key: string, value: any): Intent`: adddata。
- `start(): Promise<any>`: with Activity startthis Intent。
- `sendBroadcast(): Promise<any>`: send。
- `startService(): Promise<any>`: startservice。

**related:**

- `IntentAction`: Intent actionstringconstants（e.g. `ACTION_VIEW`, `ACTION_SETTINGS`）。
- `IntentCategory`: Intent classstringconstants（e.g. `CATEGORY_LAUNCHER`, `CATEGORY_HOME`）。
- `IntentFlag`: used for `addFlag` 。

---

### `ContentProvider` class

and Android `ContentProvider` ，you、、updateanddeleteenddata。

**method:**

- `constructor(uri: string)`: using `ContentProvider` URI createinstance。
- `query(...)`: data。
- `insert(values: object): Promise<string>`: newdata。
- `update(values: object, ...)`: updatenowdata。
-   `delete(...)`: deletedata。

---


yesinternalclass，forotherclasslevel `adb` and `adb shell` commandcapability。throughyounotneedwantusingit。

**method:**

- `executeAdb(command: string, ...)`: original `adb` command。
- `executeShell(command: string, ...)`: `adb shell` command。