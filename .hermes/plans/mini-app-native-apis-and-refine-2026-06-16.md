# Twent Mini-App: Native APIs + Refine Tool + Native AI

Date: 2026-06-16
Author: Hermes Agent
Branch: main → origin/main (clean)
Build hash: TBD (CI-verified)

## Goal

Three enhancements to the Twent mini-app system:

1. **`refine_mini_app` tool** — AI agent can surgically edit or rewrite the
   HTML/CSS/JS of an existing mini-app. Supports replace-block, replace-file,
   append, insert-after, delete-block, and manifest-only updates
   (add/remove native_apis, add/remove ai_features).

2. **All Android APIs natively accessible from mini-apps** — every mini-app can
   use location, mic, camera, device storage, health tracking (step counter,
   heart rate, sleep, distance, calories), media files (images/video/audio),
   contacts, SMS, call log, phone state, calendar, battery, network, Wi-Fi,
   Bluetooth, NFC, sensors (accel/gyro/light/prox/baro), vibration, flashlight,
   and alarms. Each `create_mini_app` and `refine_mini_app` call accepts a
   `native_apis` parameter listing the APIs the mini-app will use.

3. **Native AI auto-routing** — every mini-app automatically uses the
   user-configured LLM/provider/key from the AI Chat page. The
   `create_mini_app` and `refine_mini_app` tools accept `ai_features` booleans
   (text_gen, vision, stt, tts) so the AI agent declares which AI features the
   mini-app will use. Mini-app JS can call `OperitMiniAppNative.ai.*` for any
   enabled feature without any extra config.

## Files Read (audit-checklist compliance)

| Path | Purpose |
|---|---|
| `app/src/main/java/com/ai/assistance/operit/core/tools/ToolRegistration.kt` (1-2365) | Where `create_mini_app` is registered (lines 1515-1611); place to add `refine_mini_app` |
| `app/src/main/java/com/ai/assistance/operit/data/miniapp/MiniAppScaffold.kt` (1-484) | Scaffold data class (FromPrompt/FromTemplate/FromFiles) — extend all 3 |
| `app/src/main/java/com/ai/assistance/operit/data/miniapp/MiniAppManager.kt` (1-354) | Manager — add updateMiniApp/refineMiniApp |
| `app/src/main/java/com/ai/assistance/operit/data/miniapp/MiniAppStorage.kt` (1-237) | Disk persistence — already supports saveFile/loadFile |
| `app/src/main/java/com/ai/assistance/operit/data/miniapp/PermissionMapper.kt` (1-122) | Web↔Android permission map — expand to cover all APIs |
| `app/src/main/java/com/ai/assistance/operit/data/model/MiniApp.kt` (1-90) | Data model + `MiniAppPermission` enum (7 entries) — extend to ~30 |
| `app/src/main/java/com/ai/assistance/operit/ui/features/miniapp/MiniAppScreen.kt` (1-675) | UI; MiniAppViewModel; viewer; permission banner |
| `app/src/main/java/com/ai/assistance/operit/ui/features/miniapp/MiniAppWebView.kt` (1-202) | WebView factory + JsInterface — add 3 bridges, expand permission handler |
| `app/src/main/java/com/ai/assistance/operit/ui/features/miniapp/MiniAppAiBridge.kt` (1-160) | AI bridge — add TTS/STT/capabilities methods |
| `app/src/main/java/com/ai/assistance/operit/ui/features/chat/webview/LocalWebServer.kt` (1-704) | Web server + JS bridge injection (line 310-353) — extend script |
| `app/src/main/java/com/ai/assistance/operit/api/chat/enhance/MultiServiceManager.kt` (1-344) | Service routing by `FunctionType` — already routes to user config |
| `app/src/main/java/com/ai/assistance/operit/data/model/FunctionType.kt` (1-13) | Enum: CHAT, IMAGE_RECOGNITION, AUDIO_RECOGNITION, VIDEO_RECOGNITION |
| `app/src/main/java/com/ai/assistance/operit/core/config/SystemToolPrompts.kt` (1-463) | LLM-facing tool prompts (mini-app block at line 244) — update |
| `app/src/main/java/com/ai/assistance/operit/core/config/ComprehensiveToolOverview.kt` (1-413) | LLM system prompt (mini-app section at line 360) — update |
| `app/src/main/java/com/ai/assistance/operit/api/chat/brain/TwToolsetProvider.kt` (1-269) | Tool-to-toolset map (mini-app in ANDROID at line 159-161) — add refine_mini_app |
| `app/src/main/java/com/ai/assistance/operit/data/model/AITool.kt` (1-37) | `ToolParameter(name, value: String)` — all params are Strings |
| `app/src/main/java/com/ai/assistance/operit/core/tools/AIToolHandler.kt` (1-274) | Tool registration; single source of truth |
| `app/src/main/AndroidManifest.xml` (1-415) | Already has many permissions; add missing ones |
| `app/src/main/res/values/strings.xml` (4053-4058) | Add `toolreg_refine_mini_app_desc` |
| `app/src/main/res/values-en/strings.xml` (4713-4718) | Add `toolreg_refine_mini_app_desc` |

## Architecture

### New file 1: `data/miniapp/MiniAppNativeApi.kt`

Single source of truth for every Android API a mini-app can request. Each entry:

- `id: String` — short stable id the LLM uses (e.g. `LOCATION_FINE`)
- `displayName: String` — human-readable
- `description: String` — what it does
- `category: NativeApiCategory` — LOCATION, MEDIA, SENSORS, HEALTH, COMMUNICATION, etc.
- `androidPermissions: Set<String>` — Android permission constants
- `webPermission: String?` — WebView permission name if mapped
- `jsNamespace: String` — JS bridge namespace (e.g. `native.location`)
- `jsMethod: String` — JS bridge method (e.g. `getCurrentPosition`)

Catalog (~30 entries):
- LOCATION_FINE, LOCATION_COARSE
- CAMERA, MICROPHONE
- STORAGE_READ, STORAGE_WRITE, STORAGE_MANAGE
- MEDIA_IMAGES, MEDIA_VIDEO, MEDIA_AUDIO
- CONTACTS_READ, CONTACTS_WRITE
- CALENDAR_READ, CALENDAR_WRITE
- SMS_READ, SMS_SEND
- CALL_LOG, PHONE_STATE
- NOTIFICATIONS
- BATTERY
- NETWORK_STATE, WIFI_INFO
- BLUETOOTH, BLUETOOTH_LE
- NFC
- SENSOR_ACCELEROMETER, SENSOR_GYROSCOPE, SENSOR_LIGHT, SENSOR_PROXIMITY, SENSOR_BAROMETER, SENSOR_STEP_COUNTER
- HEALTH_STEPS, HEALTH_HEARTRATE, HEALTH_SLEEP, HEALTH_DISTANCE, HEALTH_CALORIES (Health Connect / Google Fit)
- VIBRATE
- FLASHLIGHT
- ALARM_SET

### New file 2: `data/miniapp/MiniAppAiFeatures.kt`

```kotlin
@Serializable
data class MiniAppAiFeatures(
    val textGen: Boolean = true,   // always-on default; aiSendMessage
    val vision: Boolean = false,   // aiSendMessage(prompt, images)
    val tts: Boolean = false,      // aiSpeak(text)
    val stt: Boolean = false       // aiListen(language)
)
```

### New file 3: `ui/features/miniapp/MiniAppNativeBridge.kt`

`@JavascriptInterface` methods for each API. Each method:
1. Checks required Android permissions via `PermissionMapper`
2. If missing → calls `MiniAppPermissionRequester.request()` to trigger system dialog
3. On grant → invokes the corresponding Android API and returns JSON
4. On deny → returns `{success: false, error: "PERMISSION_DENIED"}`

Methods (sample):
- `getLocation(highAccuracy)`, `watchLocation(callback)`, `stopWatchingLocation()`
- `takePhoto()`, `recordVideo()`, `recordAudio(durationMs)`
- `pickImage()`, `pickVideo()`, `pickFile()`
- `readContacts()`, `addContact(name, phone)`, `readCalendar()`, `addCalendarEvent(...)`
- `getBatteryLevel()`, `getNetworkInfo()`, `getWifiInfo()`
- `getStepCount(since)`, `getHeartRate()`, `getSleepSession(date)`, `getDistanceToday()`, `getCaloriesToday()`
- `vibrate(ms)`, `setFlashlight(on)`, `setAlarm(triggerAtMillis, label)`
- `sendSms(to, body)`, `makeCall(number)`
- `getSensorReading(sensor, durationMs)`
- `showNotification(title, body)`, `requestNotificationPermission()`
- `getBluetoothDevices()`, `nfcReadTag()`
- `readFile(path)`, `writeFile(path, content)`, `listFiles(path)`

All return JSON strings (since `@JavascriptInterface` is restricted).

### Updated: `ui/features/miniapp/MiniAppAiBridge.kt`

Add:
- `aiSpeak(text, languageCode)` → routes to `MultiServiceManager`'s TTS-capable service (or Android `TextToSpeech` if no TTS model)
- `aiListen(languageCode, durationMs)` → uses `SpeechRecognizer` (Android built-in STT) wrapped via coroutine
- `aiCapabilities()` → returns `MiniAppAiFeatures` for the mini-app, with `vision` overridden to false if user's model doesn't support it
- `aiIsTtsSupported()`, `aiIsSttSupported()`

### Updated: `ui/features/miniapp/MiniAppWebView.kt`

- Accept `nativeApis: Set<String>` and `aiFeatures: MiniAppAiFeatures` parameters
- Register `MiniAppNativeBridge`, expanded `MiniAppAiBridge`, and a new `MiniAppPermissionRequester` helper
- Expand `WebChromeClient.onPermissionRequest` to map more web resources to Android permissions, plus auto-grant if already approved
- Add `requestPermissions(String[] androidPermissions, int requestCode, callback)` activity-result flow

### Updated: `ui/features/chat/webview/LocalWebServer.kt`

Update `injectMiniAppScripts` to expose the new `window.OperitMiniApp` API surface:

```js
window.OperitMiniApp = {
  storage: { getItem, setItem, clear },
  notify: function(message) { ... },
  getAppInfo: function() { ... },
  getCapabilities: function() { ... },
  requestPermission: function(api) { ... },  // request a single native API permission
  native: {
    location: { getCurrent, watch, stopWatching },
    camera: { takePhoto, recordVideo },
    microphone: { record },
    storage: { readFile, writeFile, listFiles },
    media: { pickImage, pickVideo, pickAudio, pickFile },
    contacts: { read, add },
    calendar: { read, add },
    health: { getSteps, getHeartRate, getSleep, getDistance, getCalories },
    sensors: { getReading },
    battery: { getLevel, isCharging },
    network: { getInfo, getWifi },
    notifications: { show, requestPermission },
    system: { vibrate, setFlashlight, setAlarm },
    communication: { sendSms, makeCall },
    bluetooth: { getDevices, connect },
    nfc: { readTag }
  },
  ai: {
    sendMessage, isVisionSupported, getModelName,
    speak, listen, isTtsSupported, isSttSupported, capabilities
  }
}
```

### Updated: `core/tools/ToolRegistration.kt`

#### `create_mini_app` — add new params

- `native_apis: string` — CSV of MiniAppNativeApi ids (e.g. `"LOCATION_FINE,HEALTH_STEPS,BATTERY"`)
- `ai_text_gen: boolean` — default true
- `ai_vision: boolean` — default false
- `ai_tts: boolean` — default false
- `ai_stt: boolean` — default false

Backward-compat: keep `required_permissions` and `web_permissions` (CSV) and translate to `native_apis` internally.

#### `refine_mini_app` — new tool

Required: `app_id`
Optional:
- `file: string` — target file (`index.html`, `style.css`, `app.js`, or any file). Default: `index.html`.
- `mode: string` — `replace_block` | `replace_file` | `append` | `insert_after` | `delete_block` | `manifest_only`. Default: `replace_block`.
- `old: string` — for `replace_block`/`delete_block`/`insert_after`: the exact substring to find (fuzzy match via Levenshtein or simple `indexOf` after normalization)
- `new: string` — for `replace_block`/`replace_file`/`append`/`insert_after`: the content to insert
- `anchor: string` — for `insert_after`: the substring to find, then insert `new` after it
- `add_native_apis: string` — CSV of MiniAppNativeApi ids to add
- `remove_native_apis: string` — CSV of ids to remove
- `add_ai_features: string` — CSV (`text_gen,vision,tts,stt`)
- `remove_ai_features: string` — CSV

Behavior:
- Loads the mini-app, reads the target file, applies the edit, writes back, updates `updatedAt`
- If `mode=manifest_only`, skips file edits and just updates the manifest's `nativeApis` / `aiFeatures`
- If `add_native_apis` adds an API not previously declared → `requiredPermissions` is also unioned with the new API's permissions
- Idempotent: re-running with same args yields same result (and overwriting the whole file via `replace_file` is supported for full rewrites)

#### `get_mini_app` — new tool

Returns the manifest of a single mini-app by ID, including `nativeApis`, `aiFeatures`, file list. Required for the agent to inspect current state before refining.

### Updated: `data/miniapp/MiniAppManager.kt`

Add:
- `refineMiniApp(id: String, refinement: MiniAppRefinement): Result<MiniApp>`
- `updateNativeApis(id: String, add: Set<String>, remove: Set<String>): Result<MiniApp>`
- `updateAiFeatures(id: String, add: Set<String>, remove: Set<String>): Result<MiniApp>`
- `updateFile(miniApp: MiniApp, fileName: String, newContent: String): Result<Unit>` (replaces a file)
- `addFile(miniApp: MiniApp, fileName: String, content: String): Result<Unit>` (adds a new file)

### Updated: `api/chat/brain/TwToolsetProvider.kt`

Add `refine_mini_app` and `get_mini_app` to `ANDROID_TOOLS` set at line 159-161.

### Updated: `core/config/SystemToolPrompts.kt` (line 244 mini-app block)

Replace the `miniAppTools` block to include:
- `refine_mini_app` and `get_mini_app` ToolPrompts
- New `native_apis` / `ai_*` params on `create_mini_app`
- Detailed description of the JS bridge surface and the full native API catalog

### Updated: `core/config/ComprehensiveToolOverview.kt` (line 360 mini-app section)

Replace the mini-app section with a comprehensive doc that lists:
- The full native API catalog (id → description)
- The AI capabilities (text_gen / vision / tts / stt)
- The JS API surface (`window.OperitMiniApp.native.*`, `window.OperitMiniApp.ai.*`)
- How to call `create_mini_app` and `refine_mini_app`

### Updated: `res/values/strings.xml` & `values-en/strings.xml`

Add:
- `toolreg_refine_mini_app_desc` — "Refine mini-app: %1$s"
- `toolreg_get_mini_app_desc` — "Get mini-app: %1$s"

### Updated: `AndroidManifest.xml`

Add missing permissions (some may already be present, verify):
- `android.permission.ACTIVITY_RECOGNITION` (pedometer / step counter)
- `android.permission.BODY_SENSORS` (heart rate)
- `android.permission.HIGH_SAMPLING_RATE_SENSORS`
- `android.permission.READ_MEDIA_IMAGES` (Android 13+)
- `android.permission.READ_MEDIA_VIDEO`
- `android.permission.READ_MEDIA_AUDIO`
- `android.permission.READ_CONTACTS` (already there? verify)
- `android.permission.WRITE_CONTACTS`
- `android.permission.READ_CALENDAR`
- `android.permission.WRITE_CALENDAR`
- `android.permission.READ_SMS` (already there)
- `android.permission.SEND_SMS` (already there)
- `android.permission.READ_CALL_LOG`
- `android.permission.READ_PHONE_STATE` (already there? verify)
- `android.permission.ACCESS_NETWORK_STATE` (already there)
- `android.permission.ACCESS_WIFI_STATE`
- `android.permission.CHANGE_WIFI_STATE`
- `android.permission.BLUETOOTH` (≤ API 30)
- `android.permission.BLUETOOTH_ADMIN`
- `android.permission.BLUETOOTH_CONNECT` (API 31+)
- `android.permission.BLUETOOTH_SCAN` (API 31+)
- `android.permission.NFC`
- `android.permission.WAKE_LOCK` (already there)
- `android.permission.VIBRATE`
- `android.permission.FLASHLIGHT` (no such permission — handled via `CameraManager`)
- `android.permission.SCHEDULE_EXACT_ALARM` (already there)

### Updated: `data/miniapp/PermissionMapper.kt`

Expand `WEB_TO_ANDROID`, `PERMISSION_DISPLAY_NAMES`, and add a `webPermissionToAndroid` lookup that maps from the LLM-declared `MiniAppNativeApi.id` to one or more Android permission constants. Used by:
- `MiniAppNativeBridge` to gate each method
- `ToolRegistration.create_mini_app` executor to translate `native_apis` → `requiredPermissions`
- `MiniAppWebView` WebChromeClient to map `PermissionRequest.RESOURCE_*` → Android permission

## Verification

1. CI build green (`gh run watch` on the next push)
2. `gh run view <run-id> --log-failed` for any Kotlin compile errors
3. Once CI passes, user can install the APK and try:
   - "Create a step counter mini-app" → should call `create_mini_app` with `native_apis=["HEALTH_STEPS","NOTIFICATIONS"]`, `ai_text_gen=true`
   - "Refine it to add a daily goal" → should call `refine_mini_app` with surgical edit
   - "Create a calorie tracker that uses camera" → should call `create_mini_app` with `native_apis=["CAMERA","HEALTH_STEPS","HEALTH_CALORIES"]`, `ai_vision=true`
   - "Add a voice input button" → refine_mini_app with `add_ai_features="stt"`
4. Confirm `BUILD_SHA` displayed in dev diagnostics matches the pushed commit

## Pitfalls

- `ToolParameter.value` is `String` — array params must be CSVs (e.g. `native_apis="LOCATION_FINE,CAMERA"`) or JSON-encoded
- `runBlocking` is used in `MiniAppJsInterface` already — keep new methods consistent; switch to coroutine `withContext(Dispatchers.IO)` where possible
- `PermissionRequest` only fires for Web APIs (camera/mic/geolocation/midi) — other permissions (contacts, storage, notifications) must be requested via the JS bridge calling `OperitMiniApp.native.requestPermission('CONTACTS_READ')` which triggers a `ActivityResultContracts.RequestMultiplePermissions` flow
- Health data access requires Health Connect setup on Android 14+ — fall back to `SensorManager` step counter (`TYPE_STEP_COUNTER`) on older devices
- `MiniAppScaffold.FromPrompt` is intentionally NOT used (the AI agent produces `FromFiles` after generating HTML/CSS/JS) — keep that contract
- Do Not add the new tool to the `local-helpers` block in `AndroidToolBridge.kt` — that bridge is for in-chat GenUI, not mini-app tools (the skill warned about this)
- The AI bridge methods are all `runBlocking`-wrapped today; new TTS/STT methods can also be `runBlocking` for consistency
