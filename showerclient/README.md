
minimize Shower ，only **e.g.andusing** description。

---

## 1. adddependent

in App module `build.gradle.kts` medium：

```kotlin
dependencies {
    implementation(project(":showerclient"))
}
```

---


`showerclient` not shell command，onlyviainterfaceouterwantcapability：

```kotlin
fun interface ShellRunner {
    suspend fun run(command: String, identity: ShellIdentity): ShellCommandResult
}
```

in App modulemediumactuallynowit，inappstartwhen：

```kotlin
class OperitShowerShellRunner : ShellRunner {
    override suspend fun run(command: String, identity: ShellIdentity): ShellCommandResult {
// ininsideyou shell
// resultconvertdone ShellCommandResult back
    }
}

class YourApplication : Application() {
    override fun onCreate() {
        super.onCreate()

        ShowerEnvironment.shellRunner = OperitShowerShellRunner()
    }
}
```

`ShellIdentity` used for，e.g. `DEFAULT` / `SHELL` / `ROOT`，peryouitemneedwantmapi.e.can。

---

## 3. Shower Server JAR（alreadybuilt-in）

alreadyviainmodulebuilt-in `shower-server.jar`：

- App **notneedwant** againmanualor JAR file；
- whenwillautofrom `assets` medium，copyto `/sdcard/Download/Operit/shower-server.jar`，againto `/data/local/tmp/shower-server.jar`。

---


Shower server startback，willvia `IShowerService` `IBinder` send。 App needwantinmediumit：

protocol（anditem）：

 - **Action**：`com.twent.action.SHOWER_BINDER_READY`
 - **Extra key**：`binder_container`
 - **Extra type**：`com.ai.assistance.shower.ShowerBinderContainer`（`Parcelable`，internalincluding `IBinder`）

```kotlin
class ShowerBinderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_SHOWER_BINDER_READY) return

        val container = intent.getParcelableExtra<ShowerBinderContainer>(EXTRA_BINDER_CONTAINER)
        val binder = container?.binder ?: return
        val service = IShowerService.Stub.asInterface(binder)
        ShowerBinderRegistry.setService(service)
    }

    companion object {
        const val ACTION_SHOWER_BINDER_READY =
            "com.twent.action.SHOWER_BINDER_READY"
        const val EXTRA_BINDER_CONTAINER = "binder_container"
    }
}
```

in `AndroidManifest.xml` register Receiver（**needwant `exported=true`**，becausesendinindependent shower-server intoinside）：

```xml
<receiver
    android:name=".ShowerBinderReceiver"
    android:exported="true">
    <intent-filter>
        <action android:name="com.twent.action.SHOWER_BINDER_READY" />
    </intent-filter>
</receiver>
```

description：

- shower-server will `PackageManager.queryBroadcastReceivers(Intent(ACTION_SHOWER_BINDER_READY))` tocanthis Action Receiver，then `setComponent()` send****；ifto receiver，onlywill fallback tonext `sendBroadcast()`。
- becausethis App offkeyyes：**Manifest insidelight intent-filter action **，in `onReceive()` inside `ShowerBinderContainer` `ShowerBinderRegistry.setService()`。

---


inneedwantusing Shower （e.g. Agent or Service）：

```kotlin
// 1）correct server alreadystartandsuccessto Binder
val ok = ShowerServerManager.ensureServerStarted(context)
if (!ok) return

// 2）create / updateshow
val displayOk = ShowerController.ensureDisplay(
    context = context,
    width = 1080,
    height = 2400,
    dpi = 480,
    bitrateKbps = 8000,
)
if (!displayOk) return
```

aftercanwithvia `ShowerController` sendinputevent：

```kotlin
ShowerController.touchDown(x, y)
ShowerController.touchMove(x, y)
ShowerController.touchUp(x, y)
ShowerController.key(KeyEvent.KEYCODE_BACK)
```

graph：

```kotlin
val pngBytes: ByteArray? = ShowerController.requestScreenshot()
```

---

## 6. usingbuilt-invideocomponent（optional）

ifyoucomplexbuilt-invideodecodeand，canwithusing：

- `com.ai.assistance.showerclient.ShowerVideoRenderer`
- `com.ai.assistance.showerclient.ui.ShowerSurfaceView`

：inlevelmedium Shower ：

```kotlin
// SurfaceView（alsocanwith ui.ShowerSurfaceView level）
class ShowerSurfaceView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : com.ai.assistance.showerclient.ui.ShowerSurfaceView(context, attrs)
```

`ui.ShowerSurfaceView` internalalreadyviayou：

- wait `ShowerController.getVideoSize()` just；
- in `surfaceCreated` when `ShowerVideoRenderer.attach(surface, w, h)`；
- `ShowerController` intocallbackto `ShowerVideoRenderer.onFrame`；
- in `surfaceDestroyed` whencleanup handler `detach()`。

ifyouneedwantcustomdecode/（、streametc.），canwithnotusingcomponent，yesactuallynow：

```kotlin
ShowerController.setBinaryHandler { frame: ByteArray ->
// decode
}
```

---


- you：`ShellRunner`、；
- ：`ShowerServerManager` + `ShowerController` + optional `ShowerVideoRenderer` / `ui.ShowerSurfaceView`；
- ：** ShellRunner → start server → Binder → ensureDisplay → sendinput / video**。
