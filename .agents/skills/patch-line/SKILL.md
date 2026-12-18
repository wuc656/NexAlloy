---
name: patch-line
description: Develop, debug, and verify NexAlloy DexKit fingerprints and Xposed hooks for LINE (jp.naver.line.android), covering display/Smart Channel ads, tab/Home/UI clutter filters, unsent messages, unread mode, VoIP call recording, and naver_line SQLite notification expansion.
---

# Patch LINE (`jp.naver.line.android`)

Develop, debug, and verify NexAlloy's LINE runtime hooks and DexKit finders.

## Scope, Defaults & Sources

- **Package**: `jp.naver.line.android` (e.g. `26.20.0`).
- **Local code**: `app/src/main/java/io/github/nexalloy/morphe/line/` (`LineHook.kt`, `ads/`, `navigation/`, `home/`, `premium/`, `misc/`, `chat/`, `call/`, `notification/`, `shared/`).
- **Upstream references**: [andrewliang25/morphe-patches](https://github.com/andrewliang25/morphe-patches) and [gomjirak0803/line-notification-patches](https://github.com/gomjirak0803/line-notification-patches).
- **Default selection policy**: ONLY `HideLineAdViews` and `RemoveLineBannerAds` have `use = true`. All other LINE patches (including `BlockLineAnalytics`, tabs, Home, UI, chat, call, notifications) must keep `use = false`.

## LINE Obfuscation & Bytecode Patterns

- Hybrid R8 obfuscation: top-level obfuscated packages (`Lhe8/u;`, `Lz98/c;`, `Lnl2/h$b;`, `Lxh5/h2;`) coexist with kept feature namespaces (`com.linecorp.line.ladsdk.ui.*`, `com.linecorp.voip2.*`, `com.linecorp.line.wallet.*`, `jp.naver.line.android.activity.openuri.OpenUriActivity`).
- **Server flag helper** (`shared/LineShared.kt` -> `findServerFlagAccessor(key)`): Scans for `const-string "<flag_key>"` immediately followed by a 0-arg `() -> boolean` method invocation.
- **Home module filter** (`LineHomeModuleFilter`): Hooks `PageData(modules=` constructors taking `List` as arg `0` and filters items using reflected `module.getType()`.

## Key Hook Invariants & Version Breakpoints (Verified through 26.20.0)

- **Ads & Analytics** (`ads/HideAdsPatch.kt`):
  - Collapse `LadAdView` and `LyadAdView` in `onAttachedToWindow` (`height = 0`, `View.GONE`).
  - Hide `FrameLayout` arg `0` in `lineSmartChannelControllerClass` 5-arg constructor (`LayoutInflater.inflate`).
  - Return `null` on Thrift `getBanners` and `getPrefetchableBanners`.
  - Skip `TrackingManagerTask` (`AtomicReference.compareAndSet`) when `BlockLineAnalytics` is enabled.
- **Chat** (`chat/ChatPatches.kt`):
  - `KeepLineUnsentMessages` (`lineUnsentGuardCheckMethod`): Must match both `isUnsentMessage` invoke / `IF_NEZ` (`26.20+` in `Lhe8/u;.invoke`) and legacy `IF_EQZ` + `GOTO` to prevent `chat_history` overwrite.
  - `KeepLineChatsUnread`: Suppresses open-on-view read-receipt sends.
- **VoIP Call Recording** (`call/CallRecordingPatches.kt`):
  - Never hardcode enum class names — resolve the `UNMETERED` / `CONNECTED` network enum dynamically under `com.linecorp.voip2.*` (moved to `com.linecorp.voip2.feature.premiumcall.impl.export.upload.b$a` in 26.20).
  - `SaveLineCallRecordingsToDevice` forces storage target to `DEVICE_STORAGE`.
- **External Browser** (`misc/HideUiClutterPatches.kt`):
  - Never hardcode `name = "a"` on `lineOpenUriIntentBuilderMethod` (renamed to `b` in 26.20) and resolve the `OpenUriActivity$a` parameter index dynamically from `method.parameterTypes`.
- **Notifications** (`notification/LineNotificationPatches.kt`):
  - Hooks `NotificationManager.notify(String, int, Notification)` for `NOTIFICATION_TAG_MESSAGE` + `line.chat.id` (excluding `line.square.notification`).
  - `ExpandLineChatNotifications` opens `context.getDatabasePath("naver_line")` with `SQLiteDatabase.OPEN_READONLY`, querying `chat_history` (note LINE's schema column spelling `attachement_type`) and `contacts`.

## Verification & Device Debugging

1. Split APKs on device: `adb shell pm path jp.naver.line.android` outputs `base.apk` + config splits; pull `base.apk` as `jp.naver.line.android-<ver>.apk`.
2. Temporarily map `"jp.naver.line.android" -> "line"` in `FingerprintTestReport.appFor` and scan `*Kt` files in `FingerprintsKtTest.kt`, run `./gradlew :app:testDebugUnitTest --tests io.github.nexalloy.FingerprintsKtTest --console=plain`, and verify `app/build/reports/fingerprints/testDebugUnitTest.json`.
3. Clean up `app/src/test/` (`git checkout -- app/src/test/`) and pulled APK/temp files before committing.
4. Runtime debug: `adb shell am force-stop jp.naver.line.android` and inspect `adb logcat -d | Select-String "LINE "`.
