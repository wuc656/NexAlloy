---
name: patch-messenger
description: Develop, debug, and verify NexAlloy DexKit fingerprints and Xposed hooks for Messenger (com.facebook.orca), covering ItemListProcessorInterfaceSpec InboxAdsItem filtering, ad entry/impression suppression, and LatStatusJob attribution blocking.
---

# Patch Messenger (`com.facebook.orca`)

Develop, debug, and verify NexAlloy's Messenger ad-blocking hooks and DexKit finders.

## Scope & Sources

- **Package**: `com.facebook.orca` (5-part `versionName`, e.g. `590.0.0.61.199`).
- **Local code**: `app/src/main/java/io/github/nexalloy/morphe/messenger/` (`MessengerHook.kt`, `ads/Fingerprints.kt`, `ads/HideInboxAdsPatch.kt`).
- **Upstream reference**: [SysAdminDoc/HushMessenger](https://github.com/SysAdminDoc/HushMessenger).

## Redex Dispatcher Architecture & Version Breakpoints (Verified through 590.0)

- **Inbox Ads Filtering (`inboxAdsProcessorMethods`)**:
  - Messenger `586+` / `590+` splits `ItemListProcessorInterfaceSpec` across multiple concrete Redex dispatchers (`LX/2dQ;->FuS`, `LX/3M7;->FuS`, `LX/3rX..3rb;->FuS`) taking trailing `(..., ImmutableList, String) -> ImmutableList` and referencing `"messaging.inbox.itemlistprocessor.ItemListProcessorInterfaceSpec"`.
  - Hook **all** matched concrete methods and rebuild the filtered list via `ImmutableList.copyOf(Collection)` when `com.facebook.messaging.business.inboxads.common.InboxAdsItem` (kept class name) appears.
- **Legacy Supplier (`LoadInboxAdsFingerprint`)**:
  - `InboxAdsItemSupplierImplementation` (`"ads_load_begin"`, `"inbox_ads_fetch_start"`) applies only on `<=585` — keep `@RequireAppVersion(maxVersion = "585.99.99.99.99")`.
- **Ad Entry Events (`adEntryEventMethod`)**:
  - Matches `void` method logging click-to-message ad entry (`"ad_id"` + `"page_id"` on `<=587`, or `"ad_impression_client_token"` on `588+`) -> `DO_NOTHING`.
- **Impression & Attribution Suppression**:
  - `InboxVisibilityEventFingerprint` + `scopedHook(::inboxVisibilityLoggerMethod.member)` drops `"inbox2_vr"` logging without disrupting `ReqContext` close or tracker state.
  - `attributionUploadMethod` silences `com.facebook.attribution.LatStatusJob` (`"AttributionIdUpdate"`).

## Verification & Runtime Debugging

1. Pull `base.apk` from device as `app/binaries/fork_verify/com.facebook.orca-<ver>.apk`.
2. Temporarily map `"com.facebook.orca" -> "messenger"` in `FingerprintTestReport.appFor`, run `./gradlew :app:testDebugUnitTest --tests io.github.nexalloy.FingerprintsKtTest --console=plain`, and confirm all active finders match (`LoadInboxAdsFingerprint` skipped on `586+`).
3. Clean up `app/src/test/` (`git checkout -- app/src/test/`) and pulled APK/temp files before committing.
4. Runtime debug: `adb shell am force-stop com.facebook.orca` and inspect `adb logcat -d | Select-String "Messenger:"`.
