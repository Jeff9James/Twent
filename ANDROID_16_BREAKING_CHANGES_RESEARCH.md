# Android 16 (API 36) Breaking Changes Research

## Summary for Apps with Overlay Windows, Foreground Services, and SYSTEM_ALERT_WINDOW

### 1. EDGE-TO-EDGE ENFORCEMENT (Targeting API 36)
- `R.attr#windowOptOutEdgeToEdgeEnforcement` is **deprecated and disabled**
- Apps targeting API 36 **cannot opt out** of edge-to-edge display
- Applies even when running on Android 15 devices
- **Impact on overlays**: Overlay windows (TYPE_APPLICATION_OVERLAY) are NOT affected by edge-to-edge enforcement since they are system windows, not activity windows. However, any Activity used to configure or display the overlay will be edge-to-edge.
- **Impact**: If your app has any Activity that launches to configure the overlay, that Activity must be edge-to-edge compliant

### 2. PREDICTIVE BACK (Targeting API 36)
- Predictive back system animations (back-to-home, cross-task, cross-activity) are **enabled by default**
- `onBackPressed()` is **no longer called**
- `KeyEvent.KEYCODE_BACK` is **no longer dispatched**
- Must migrate to `OnBackInvokedCallback` or temporarily opt out via `android:enableOnBackInvokedCallback="false"`
- **Impact on overlays**: If your overlay intercepts back button events via `onBackPressed()` or `dispatchKeyEvent()`, it will break. The back event will not reach your overlay's Activity/Service.

### 3. FOREGROUND SERVICE CHANGES (All Apps on Android 16)
- **Jobs with foreground services**: Jobs executing concurrently with a foreground service now **adhere to job runtime quota**
- `JobInfo#setImportantWhileForeground(boolean)` is **fully deprecated and non-functional** (deprecated since API 31)
- `JobInfo#isImportantWhileForeground()` always returns `false`
- **Impact**: If your overlay service uses a foreground service and also runs jobs (via WorkManager, JobScheduler, DownloadManager), those jobs will be subject to runtime quotas even while the foreground service is running

### 4. LARGE SCREEN ORIENTATION/RESIZABILITY (Targeting API 36)
- `screenOrientation` and `resizableActivity` manifest attributes are **ignored** on displays with smallest width >= 600dp
- Apps fill entire display window regardless of aspect ratio
- **Impact on overlays**: While overlay windows themselves are not directly affected, the underlying activity that manages the overlay will behave differently on large screens (tablets, foldables, desktop mode)

### 5. ACCESSIBILITY CHANGES (All Apps on Android 16)
- `announceForAccessibility()` and `TYPE_ANNOUNCEMENT` accessibility events are **deprecated**
- Should use `Activity.setTitle()`, `setAccessibilityPaneTitle()`, or `setAccessibilityLiveRegion()` instead
- **Impact on overlays**: If your overlay uses accessibility announcements for user feedback, they may not work as expected

### 6. EXPLICIT INTENT MATCHING (Targeting API 36)
- Explicit intents must match the target component's intent filter
- Intents without an action cannot match any intent filter
- **Impact on overlays**: If your overlay service communicates with other components via explicit intents, ensure they match the target's intent filter

### 7. LOCAL NETWORK PERMISSION (Opt-in initially, enforced later)
- New runtime permission required for local network access
- Initially opt-in only, enforcement coming later
- **Impact**: If your overlay/service accesses local network resources, prepare for future permission requirements

## Specific Considerations for TYPE_APPLICATION_OVERLAY

### Touch Event Dispatching
- No specific breaking changes to touch event dispatching in TYPE_APPLICATION_OVERLAY windows were found in the official documentation
- However, the **predictive back changes** mean that back gesture/button behavior through overlays will differ
- Apps should test overlay touch handling thoroughly, especially:
  - `FLAG_NOT_TOUCH_MODAL` behavior
  - `FLAG_WATCH_OUTSIDE_TOUCH` behavior  
  - Touch event interception in overlay views

### WindowManager.LayoutParams Flags
- `setDecorFitsSystemWindows(boolean)` is fully deprecated (since API 30, but now may be removed)
- `WindowInsetsController` is the replacement for managing system bars
- No specific changes to overlay window flags (TYPE_APPLICATION_OVERLAY, FLAG_NOT_TOUCH_MODAL, etc.) were documented as breaking

### SYSTEM_ALERT_WINDOW Permission
- No changes to the permission model itself
- The permission still requires user grant via Settings > Apps > Special app access
- On Android 16, the permission flow remains the same

## Recommendations for the App

1. **Test overlay windows thoroughly on Android 16**: While no direct overlay breaking changes were documented, the cumulative effect of edge-to-edge, predictive back, and accessibility changes may affect overlay behavior
2. **Migrate from onBackPressed()**: If your overlay Activity uses onBackPressed(), migrate to OnBackInvokedCallback
3. **Update accessibility handling**: Replace announceForAccessibility() calls with appropriate alternatives
4. **Review job/foreground service interaction**: If your overlay service uses both foreground services and scheduled jobs, test that jobs still execute correctly
5. **Test on large screens**: If targeting API 36, test overlay behavior on foldables and tablets where orientation restrictions are removed
