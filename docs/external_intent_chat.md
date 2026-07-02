# External Intent API: `EXTERNAL_CHAT`

documentdescription**independentatstreamsystem**externalinterface：externalappviasend Intent（`com.twent.EXTERNAL_CHAT`） Operit startnext“sendmessage AI”request，viaresult。

thisinterfaceactuallynowat：

- `app/src/main/java/com/ai/assistance/operit/integrations/intent/ExternalChatReceiver.kt`

Manifest register：

- `AndroidManifest.xml` -> `.integrations.intent.ExternalChatReceiver`

---

## 1. Action

- **request Action**：`com.twent.EXTERNAL_CHAT`
- **defaulttime Action**：`com.twent.EXTERNAL_CHAT_RESULT`

youalsocanwithvia `reply_action` customtime action。

---

## 2. requestparameters（Intent extras）

| extra key | type | required | defaultvalue | description |
|---|---:|:---:|---:|---|
| `message` | `String` | yes | - | wantsend AI text |
| `request_id` | `String` | no | - | request ID（time，atoffrequest/response） |
| `group` | `String` | no | - | when `create_new_chat=true` when，used fornewchat |
| `create_new_chat` | `Boolean` | no | `false` | yesnocreatenewchatagainsendmessage |
| `chat_id` | `String` | no | - | sendtochat（onlywhen `create_new_chat=false` when） |
| `create_if_none` | `Boolean` | no | `true` | whennot `chat_id` currentchatwhen，yesnoautocreatechat（for `false` willwrongback） |
| `show_floating` | `Boolean` | no | `false` | yesnostart/showfloating windowservice（willtriggerstart `FloatingChatService`） |
| `auto_exit_after_ms` | `Long` | no | `-1` | when `show_floating=true` when：autoexit/offfloating windowtimeout（） |
| `stop_after` | `Boolean` | no | `false` | nextrequestendendbackyesnostopchatservice（will stop `FloatingChatService`） |
| `reply_action` | `String` | no | `com.twent.EXTERNAL_CHAT_RESULT` | time action |
| `reply_package` | `String` | no | - | ，timewillsettings `intent.setPackage(reply_package)`，used forresultbyother App |

---


Operit inprocessdonebackwillsenditem（action for `reply_action` ordefault action），e.g.down extras：

| extra key | type | description |
|---|---:|---|
| `request_id` | `String` | requestinside，time |
| `success` | `Boolean` | yesnosuccess |
| `chat_id` | `String` | chat ID（ifavailable） |
| `ai_response` | `String` | AI timecomplextext（ifavailable） |
| `error` | `String` | errorinformation（failedwhen） |

---


- `message` fornull，failedtime。
- `show_floating=true`：
- willstart/ `FloatingChatService`。
  - canvia `auto_exit_after_ms` settingsautoexit。
- `create_new_chat=true`：
- willnewchat（optional `group`）。
  - sendmessagewhennotwillusing `chat_id`（ignore `chat_id`）。
- `create_new_chat=false` `chat_id` notfornull：
- willtochatsend。
- `create_new_chat=false` `chat_id` fornull：
- default `create_if_none=true`：incurrentchatwhenautocreate。
- `create_if_none=false`：ifcurrentchatfailedtime。
- `stop_after=true`：processfinishwillstop `FloatingChatService`。

---



```bash
adb shell am broadcast \
  -a com.twent.EXTERNAL_CHAT \
  --es request_id "req-001" \
--es message "you，Ienddownsegment" \
  --es group "workflow" \
  --ez create_new_chat true \
  --ez show_floating true \
  --el auto_exit_after_ms 10000
```


```bash
adb shell am broadcast \
  -a com.twent.EXTERNAL_CHAT \
  --es request_id "req-002" \
  --es chat_id "YOUR_CHAT_ID" \
--es message "continueonly"
```


ifcurrentchatnotcreate，willbackfailed：

```bash
adb shell am broadcast \
  -a com.twent.EXTERNAL_CHAT \
  --es request_id "req-003" \
  --es message "test" \
  --ez create_if_none false
```

---


Operit willinprocessdonebacksendtime：

- default action：`com.twent.EXTERNAL_CHAT_RESULT`
- oryouinrequestmedium `reply_action`

note：

- `adb` onlycan“send”，notcanfor“”to。

ifyou**onlylet App totime**，inrequestinsidesettings：

- `reply_package = you`

Operit intimewhenwillpairsettings `intent.setPackage(reply_package)`。


downout“mostsmallavailable”（Kotlin）。youonlyneedwant：

- register `BroadcastReceiver`
- listen `EXTERNAL_CHAT_RESULT`（oryoucustom `reply_action`）
- in `onReceive()` medium extras


```kotlin
class ExternalChatResultReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != "com.twent.EXTERNAL_CHAT_RESULT") return

        val requestId = intent.getStringExtra("request_id")
        val success = intent.getBooleanExtra("success", false)
        val chatId = intent.getStringExtra("chat_id")
        val aiResponse = intent.getStringExtra("ai_response")
        val error = intent.getStringExtra("error")

        Log.d(
            "ExternalChatResult",
            "request_id=$requestId success=$success chat_id=$chatId ai_response=$aiResponse error=$error"
        )
    }
}
```


inyou App `AndroidManifest.xml` mediumregister（Android 12+ needwantlight exported）：

```xml
<receiver
    android:name=".ExternalChatResultReceiver"
    android:exported="true">
    <intent-filter>
        <action android:name="com.twent.EXTERNAL_CHAT_RESULT" />
    </intent-filter>
</receiver>
```


1) startyou App（correctintoinmoreeasy log）：

2) sendrequest（suggested `reply_package`，timebyother App ）：

```bash
adb shell am broadcast \
  -a com.twent.EXTERNAL_CHAT \
  --es request_id "req-101" \
  --es message "hello" \
  --es reply_package "YOUR.APP.PACKAGE"
```

3) you App log：

```bash
adb logcat | findstr ExternalChatResult
```

if `success=true`， `ai_response` throughwillincluding AI timecomplextext；failedwhencan `error`。


time extras：

- `request_id: String?`
- `success: Boolean`
- `chat_id: String?`
- `ai_response: String?`
- `error: String?`

youcanwith `request_id` inrequestandtimeoffstart。
