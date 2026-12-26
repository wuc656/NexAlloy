---
name: patch-threads
description: Develop, debug, and verify NexAlloy DexKit fingerprints and Xposed hooks for Threads (com.instagram.barcelona), covering BarcelonaFeedCache suspend writes, For You single-ad inserts, Redex/Pando Media.isAd resolution, and permalink reply ads.
---

# Patch Threads (`com.instagram.barcelona`)

Develop, debug, and verify NexAlloy's Threads ad-blocking hooks and DexKit finders.

## Scope & Sources

- **Package**: `com.instagram.barcelona` (5-part `versionName`, e.g. `459.0.0.50.69`).
- **Local code**: `app/src/main/java/io/github/nexalloy/morphe/threads/ads/` (`Fingerprints.kt`, `HideAdsPatch.kt`).
- **Upstream reference**: [SysAdminDoc/HushThreads](https://github.com/SysAdminDoc/HushThreads).

## Bytecode Architecture & Version Breakpoints (Verified through 460.0)

- **Post Model (`postModelClass`)**: `com.instagram.feed.media.Media` on `<=457`, Redex-obfuscated on `458+`. Matched via `getTypeName() -> "XDTMediaDict"` and constructor taking `(NodeViewScope, TreeJNI, UserSession, ...)`.
- **`Media.isAd` (`mediaIsAdMethod`)**: 0-arg `boolean` method on `postModelClass` invoking `InjectedAdCheckFingerprint` (static `(L)Z` matching `0x8669a9b0` and `"injected".hashCode()`). Also check `AD_UNIT_TYPES` enum (`AD`, `AD4AD`, `INTENT_AWARE_AD_PIVOT`, `STAND_ALONE_MULTI_AD_PIVOT`, `ADS_FEEDBACK_INTERFACE*`) on wrapper feed items (identifiable by containing both `"AD"` and `"THREAD"` constants).
- **6-Point Interception**:
  1. `adInjectorFingerprint` (`"cross_surface_duplicate_ad"`, `"Is ad pod"`) -> `XC_MethodReplacement.returnConstant(false)`.
  2. `feedPageMergeMethod` (`BarcelonaFeedCache.addAndSaveItemsFromFeedFetchSuccess`) -> filter `List` arg.
  3. `forYouListWriteMethods`: suspend `List` writes in `BarcelonaFeedCache` taking `Continuation` -> filter `List` arg.
  4. `forYouItemWriteMethods`: single-item suspend writes in `BarcelonaFeedCache` returning `forYouDoneUnitField` bare singleton when `isAdItem(item)` is true.
  5. `forYouAdInsertMethod`: handles `<=455` inline caller, `456–458` `BarcelonaFeedCacheHandler` override, and `459+` forwarded `BarcelonaFeedCache` `(Item, int)` insert returning `forYouAdInsertNoPageField` (boxed `Integer` on `<=459`, `FEED_CACHE_EMPTY` enum constant on `460+`).
  6. `PermalinkAdFetchFingerprint` (`"text_feed/threads_permalink_ads/"`) -> zero `permalinkAdResultConstructor` `(List, int)` args (`emptyList()`, `0`).

## Verification & Runtime Debugging

1. Pull `base.apk` into `app/binaries/.fork/`: `python scripts/fork_smoke_test.py pull-apks --connect <ip:port> --apps threads`
2. Run `./gradlew :app:testForkFingerprints --console=plain` and verify all 10 finders match in `app/build/reports/fingerprints/testForkFingerprints.json`.
3. Runtime debug: `python scripts/fork_smoke_test.py smoke --connect <ip:port> --apps threads` and inspect `adb logcat -d | Select-String "HushThreads"`.
