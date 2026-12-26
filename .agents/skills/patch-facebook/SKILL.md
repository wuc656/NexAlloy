---
name: patch-facebook
description: Develop, debug, and verify NexAlloy DexKit fingerprints and Xposed hooks for Facebook (com.facebook.katana), covering Redex multi-DEX obfuscation, feed/stories/Reels/Marketplace/Instant Games ad blocking, UI/tab/link hooks, and FingerprintsKtTest verification.
---

# Patch Facebook (`com.facebook.katana`)

Develop, debug, and verify NexAlloy's Facebook runtime hooks and DexKit finders.

## Scope & Sources

- **Package**: `com.facebook.katana` (5-part `versionName`, e.g. `590.1.0.55.111`).
- **Local code**: `app/src/main/java/io/github/nexalloy/morphe/facebook/` (`FacebookHook.kt`, `ads/`, `feed/`, `stories/`, `reels/`, `media/`, `misc/`, `navigation/`, `notifications/`, `settings/`).
- **Upstream references**: [SysAdminDoc/Hushfacebook](https://github.com/SysAdminDoc/Hushfacebook) and [andrewliang25/morphe-patches](https://github.com/andrewliang25/morphe-patches).
- **Permanent constraint**: `Hide post prompts` was intentionally and permanently removed — **never restore it**.
- **In-app settings**: Long-press the Facebook header logo (`WordmarkNavigationBar#createWordmarkView` / `NavigationBar` constructors) to open `FacebookSettingsDialog`. All defaults live in `FacebookSettings.DEFAULT_VALUES` (ads/tracking `true`, non-ad `false`). Every toggleable Facebook hook must check `FacebookSettings.isEnabled(KEY_*)` at runtime inside the hook callback.

## Redex Bytecode & Multi-DEX Architecture

- Modern APKs split code across 30+ `.dex` files. Meta Redex obfuscates internal classes to `LX/<4-char>;` (`X.06F1`, `X.0E03`, `X.0gAe`) and methods to `A00` / `A0W` / `BOw`.
- What survives Redex: framework/Guava/GraphQL model types (`com.facebook.auth.usersession.FbUserSession`, `com.facebook.graphql.model.GraphQLStory`, `com.google.common.collect.ImmutableList`, `ImmutableSet`, `ListenableFuture`, `SettableFuture`), log tags (`"FBShortsSponsoredPool."`, `"VideoHomeDataControllerSfdAdsUtil"`, `"Kicking off banner ads fetch"`), and GraphQL operation names (`"ProfileReelsAsyncAdsQuery"`).
- **Fast DEX triage**: Scan `zipfile.ZipFile(apk)` in Python for `.dex` entries containing raw UTF-8 anchor bytes before running `dexdump -d` or `dexsql` on only the matching 1–2 `.dex` files. Never dump all 30+ DEX files blindly.

## Key Hook Invariants & Version Breakpoints (Verified through 591.1)

- **Feed Ads** (`ads/Fingerprints.kt`, `ads/HideSponsoredPostsPatch.kt`):
  - `AddNewEdgeToCollectionFingerprint` drops `SPONSORED` / `PROMOTION` categories.
  - `EdgeSwapRunFingerprint` must support both `Runnable.run()V` (`<=589`) and `kotlin.jvm.functions.Function0.invoke()Ljava/lang/Object;` (`590+`), returning `kotlin.Unit.INSTANCE` when skipping an ad swap.
- **Reels & Watch Ads** (`ads/HideSponsoredReelsPatch.kt`):
  - Pool vends: `ReelsAdPoolVend1/2Fingerprint` (`-WVCDF-NO-AD`) plus `fbShortsPoolClass` (`"FBShortsSponsoredPool."`) direct (`fbShortsAdPoolVendMethods`) and superclass (`fbShortsInheritedPoolVendMethods`, guarded by `fbShortsPool.isInstance(param.thisObject)`). Note DexKit `MethodData.returnTypeName` uses Java dotted names like `"X.06yp"`, so exclude primitives/void via `!in PRIMITIVE_OR_VOID_TYPES` rather than `startsWith("L")`.
  - Ad-break futures: `<=589` uses `reelsAdBreakBannerFetchMethod` returning `ListenableFuture`; `590+` inlines executor submission (`reelsAdBreakBannerTaskSubmitMethod` + `reelsAdBreakBannerTaskFutureMethods`). Inactive version branches must throw `FingerprintNotApplicableException`.
  - Deferred ad state: `reelsDeferredCardStateClass` (`"UnresolvedWithDeferredCardState"`) -> walk superclass hierarchy for `reelsUnresolvedAdTickMethod`.
- **Search Ads** (`ads/HideSponsoredSearchResultsPatch.kt`):
  - Resolve `roleEnum` (`SEARCH_ADS`, `TOP_POSITION_SEARCH_ADS`, etc.) -> `moduleClass` (`LX/0E03;` via `roleEnum` + `GraphQLStory` + `ImmutableSet` fields; avoid 32-bit float-decoded hash `-537150632`) -> converters returning `ImmutableList` invoking `moduleClass.<init>`.
- **Instant Games Ads** (`ads/BlockInstantGamesAdsPatch.kt`):
  - `"getinterstitialadasync"` lives inside `postMessage(String, String)V` itself. Query `findMethod` directly (never two `addMethod` blocks in `findClass`), then derive `instantGamesRejectPromiseMethod` from `.declaredClass!!`.
- **Other Active Anchors**:
  - Affiliate cards: `reelAffiliateCardPredicateMethods` + `commentAffiliateGateMethods`.
  - Auto-refresh: `fbRefreshForRevisitMethod` (5..6 params) and non-abstract `fbWarmStartRefreshMethod`.
  - Stories: `<=585` vs `586+` `DirectSeenMutation` split; `storyAutoAdvanceMethod` supports both 1-arg `(StoryCard)V` (`591+`) and 2-arg (`<=590`).
  - Reels watch history: `WatchedPositionMutationFingerprint` anchors `"SfdVideoPositionWatchedMutation"` + `"video_id"` (`"position_ms"` pooled in `591.1+`).
  - Reels PiP: `fbReelsPipCheckMethod` + `fbReelsPipSurfaceGateMethods` (`ai_styles_drafts` + `ai_styles_receiver` / `shouldEnablePipForCurrentSurface`).
  - Feed & Media: `KeepPostDatesPatch` (`fbSubtitleCyclingRenderMethod`, `fbSubtitleCyclingTraceMethods` concrete impls + `scopedHook`); `DefaultPlaybackQualityPatch` (`fbHeroSetCustomQualityMethod`, `fbDashEvaluatorClass` + `PlaybackQuality.pick()`).

## Fingerprint Verification & Runtime Debug Workflow

1. Pull `base.apk` into `app/binaries/.fork/`: `python scripts/fork_smoke_test.py pull-apks --connect <ip:port> --apps facebook`
2. Run `./gradlew :app:testForkFingerprints --console=plain` and inspect `app/build/reports/fingerprints/testForkFingerprints.json`.
3. **Runtime debug**: Install debug APK, run `python scripts/fork_smoke_test.py smoke --connect <ip:port> --apps facebook`, long-press the logo to verify `FacebookSettingsDialog` opens, and inspect `adb logcat -d | Select-String "NexAlloy|Morphe"`.
