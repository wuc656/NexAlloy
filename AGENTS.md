# AGENTS.md

## Communication
- **Language**: Always communicate with the user in **Traditional Chinese (繁體中文)**.
- **Style**: Terse, direct, technical. Omit conversational filler. Code and technical symbols verbatim.

## Project & Fork Overview
- **Base**: Downstream fork of [NexAlloy/NexAlloy](https://github.com/NexAlloy/NexAlloy.git).
- **Core Engine**: Xposed / LSPosed runtime patcher using DexKit bytecode analysis and Morphe extension libraries.
- **Fork Target Packages**: Managed in `app/src/main/java/io/github/nexalloy/AppPatchInfo.kt`. Never discard fork hooks during upstream syncs.

### Preserved Fork Customizations & Hook Targets
- **Facebook** ([SysAdminDoc/Hushfacebook](https://github.com/SysAdminDoc/Hushfacebook))
  - Feed: Intercept `FeedUnitCollectionManager.addNewEdgeToCollection` to drop `SPONSORED` / `PROMOTION` categories; hook `EdgeSwapRun` (`Runnable.run` and 590+ `Function0.invoke`) to skip ad swaps; suppress Meta AI questions and AI related posts (`InlineRelatedPostsPlugin`); block automatic feed refresh (`onUserLeftApp`, `maybeRefreshForWarmStart`, `refreshForRevisit`).
  - Stories, Reels, Marketplace, Games & Watch History: Filter ad story buckets (including FB 588+ `List` helper callers) and suggested story buckets (`is_story_bucket_suggested` / `story_bucket_type`), stop `DirectSeenMutation` story seen reports (<=585 & 586+), block `INTERESTED_OR_NOT_INTERESTED_BUMPER` reel prompts, hold Reels/feed Reels ad pools (`FbShortsSponsoredPool` direct & inherited vend methods) & `ProfileReelsAsyncAdsQuery` sends, filter server-embedded Reels section/collection ads & block Reels ad-break futures (<=589 helper & 590+ executor submit/task futures), enable Reels PiP surface checks (`shouldEnablePipForCurrentSurface` & 590+ surface gates), hide affiliate product cards across comments/feed/Reels, block `SfdVideoPositionWatchedMutation` / view-time logging, rewrite `shouldSkipAdRequest` / hold ads-only Marketplace queries via `ReadableMap` proxy, and reject `QuicksilverAndroid` Instant Games ad requests.
  - Telemetry & Prefetch: Block background ad prefetch workers, promotional notifications (respecting `KEY_BLOCK_PROMO_NOTIFS`), and Audience Network SDK initialization.
  - UI & Sharing: Long-press Facebook logo (`WordmarkNavigationBar#createWordmarkView` / `NavigationBar` constructors) to open `FacebookSettingsDialog` (single-source `FacebookSettings.DEFAULT_VALUES`: ads/tracking `true`, non-ad `false`); hook concrete `FbSharedPreferences` getters for bottom tab bar override; strip tracking parameters (`fbclid`), bypass `/share/` wrapped-URL cache in `LinkSharingController`, and optionally open outbound links in the system browser (`OpenLinksInExternalBrowser`).
  - Feed & Media: `KeepPostDates` (`fbSubtitleCyclingRenderMethod` + `scopedHook`), `DefaultPlaybackQuality` (`PlaybackQuality.pick()` via `fbHeroSetCustomQualityMethod` / `fbDashEvaluatorClass`).
  - Note: `Hide post prompts` and `HoldReelFor2x` were intentionally removed. Do not restore.
- **LINE** ([andrewliang25/morphe-patches](https://github.com/andrewliang25/morphe-patches) & [gomjirak0803/line-notification-patches](https://github.com/gomjirak0803/line-notification-patches))
  - Ads & Analytics: Collapse `LadAdView` / `LyadAdView` / Smart Channel banner containers, return `null` on `getBanners` / `getPrefetchableBanners`, and neutralize `TrackingManagerTask` UTS analytics initialization.
  - Navigation, Home, Premium & UI: Filter main bottom tabs (`HideLineVoomTab`, `HideLineTodayTab`, `HideLineShoppingTab`, `HideLineWalletTab`), filter Home feed (`HomeFeed*`) and promo/ad modules (`HomePageData`), disable LINE Premium market/backup/CMS gates (`DisableLinePremium`), suppress AI/header/menu clutter (`HideLineAgentIButtons`, `HideLineAiFriendsButton`, `HideLineAiImageEdit`, `HideLineCommunityButton`, `HideLineAttachMenuExtraTools`, `HideLineNewItemBadges`), and support external browser routing (`OpenLineLinksInExternalBrowser`).
  - Chat, Calls & Notifications: Bypass `chat_history` unsend overwrites (`KeepLineUnsentMessages`), suppress open-on-view read receipts (`KeepLineChatsUnread`), unlock call recording & remove recording limits (`UnlockLineCallRecording`), save call recordings to `DEVICE_STORAGE` (`SaveLineCallRecordingsToDevice`), strip notification smart replies (`HideLineNotificationSuggestedReplies`), and expand chat notifications from local `naver_line` DB (`ExpandLineChatNotifications`).
- **Threads** ([SysAdminDoc/HushThreads](https://github.com/SysAdminDoc/HushThreads))
  - Hook `adInjectorFingerprint` to return `false`.
  - Purge injected sponsored threads (`Media.isAd` via `InjectedAdCheckFingerprint` and `AD_UNIT_TYPES` enum filter) across `BarcelonaFeedCache` page merges, For You suspend list/single-item writes, and standalone `ForYouFeedLocalDataSource` ad inserts (supporting both `<=459` `Integer` and `460+` `FEED_CACHE_EMPTY` enum); suppress permalink ads in opened post replies.
- **Instagram** ([SysAdminDoc/HushGram](https://github.com/SysAdminDoc/HushGram))
  - Hook `adInjectorFingerprint` to return `false`, filter server-embedded `"injected"` sponsored posts (excluding String tracking-token getter on 454+) & ad pivots (`INTENT_AWARE_AD_PIVOT`, `STAND_ALONE_MULTI_AD_PIVOT`) in `feedItemParserFingerprint`, suppress `enable_comment_ads` comment-sheet ad flags, and clear `ad_card_type` / `organic_card_type` comment-sheet cards.
- **Telegram** ([SysAdminDoc/HushTelegram](https://github.com/SysAdminDoc/HushTelegram))
  - Channel & Proxy Ads: Resolve `MessagesController` via `TL_messages_getSponsoredMessages` constructor shape (and `getSponsoredMessages`, `sortDialogs`, `promoDialog`, `isLeftPromoChannel`, `DialogFilter.includesDialog` 13.3.1+ trailing boolean, `AccountInstance.getMessagesController` via bytecode-shape DexKit lookups) so R8-obfuscated builds match reliably to return `null` on sponsored messages and hide cached sponsored proxy channels.
  - Video Player Ads: Hook `VideoAdsLoadFingerprint` (`newInstance(GET_SPONSORED_MESSAGES)`) with `XC_MethodReplacement.DO_NOTHING`.
  - Search Ads: Intercept `ConnectionsManager.sendRequest` to drop `TL_contacts_getSponsoredPeers` payloads without breaking normal global search.
- **Twitch** ([hoomans-morphe-patches](https://github.com/arandomhooman/hoomans-morphe-patches) & [De-Vanced](https://github.com/RookieEnough/De-Vanced))
  - Live Stream Ads: Intercept `LiveManifestUrlBuilderFingerprint` (`usher.ttvnw.net`) to route streams through ad-free proxy `https://as.luminous.dev/live/<channel>` using URI channel extraction with field fallback.
  - Display Ads: Intercept `DisplayAdResponseParserFingerprint` and return the `NoAd` singleton extracted directly from the parser's bytecode.
  - Video & Audio Ads: Intercept `EligibilityCheckCompleted` to force `shouldRequestAd = false`; silence `sendAudioAdsContext` presenter actions.
- **Messenger** ([SysAdminDoc/HushMessenger](https://github.com/SysAdminDoc/HushMessenger))
  - Filter `InboxAdsItem` across `ItemListProcessorInterfaceSpec` dispatcher methods (`(..., ImmutableList, String) -> ImmutableList`), silence legacy `LoadInboxAdsFingerprint` (<=585), `adEntryEventMethod` (`ad_id` + `page_id` or 588+ `ad_impression_client_token`), `InboxCustomizedImpressionTracker` (`inbox2_vr`), and `LatStatusJob` (`AttributionIdUpdate`) attribution uploads.

## Architecture & File Structure
- `app/src/main/java/io/github/nexalloy/`:
  - `PatchExecutor.kt`: Core patch loader, lifecycle dispatcher, and DexKit bridge manager.
  - `AppPatchInfo.kt`: Package name to patch mapping.
  - `morphe/`: Ported patches grouped by target app (`youtube`, `music`, `reddit`, `newx`, `facebook`, `line`, `instagram`, `threads`, `telegram`, `twitch`, `messenger`, `shared`).
- `morphe-patches`, `morphe-patches-library`, `piko`, & `piko-patches-library`: Git submodules integrating Morphe and Piko upstream assets, patches, and stubs.
- `.agents/skills/`: Project skills for upstream syncs (`merge-upstream-patches`, `write-runtime-patches`, `test-fingerprints`, `download-apks`) and fork-custom app development/debugging (`patch-facebook`, `patch-line`, `patch-instagram`, `patch-threads`, `patch-telegram`, `patch-twitch`, `patch-messenger`).
- `.github/workflows/`:
  - `release.yml`: Release CI triggered on pushing tags matching `*.*.*` or manual `workflow_dispatch` (publishes non-prerelease GitHub releases for `UpdateChecker` `/releases/latest`).
  - `android.yml`: Nightly/branch CI triggered on push to `main` or manual `workflow_dispatch`.
  - Upstream `release-pr.yml` is intentionally removed (fork uses tag-triggered `release.yml`); delete it again if an upstream merge re-adds it.
- In-app Updater (`common/UpdateChecker.kt`, `activity/SettingsActivity.kt` & `app/build.gradle.kts`):
  - Points `OWNER` to `wuc656` (`REPO = "NexAlloy"`).
  - Embeds `BuildConfig.RELEASE_TAG` (`GITHUB_REF_NAME` or `git describe --tags --abbrev=0`), keeps `versionName` as `2.0.<versionCode>` (avoiding LSPosed SemVer pre-release downgrade flags) and displays `RELEASE_TAG` in `SettingsActivity`; compares `v1.0.<N>-test` tag numbers cleanly.

## Build & Test Commands
```bash
# Build debug APK
./gradlew assembleDebug

# Run unit and fingerprint tests (upstream APKs in app/binaries/)
./gradlew test

# Pull device APKs for the 7 fork apps into app/binaries/.fork/
python scripts/fork_smoke_test.py pull-apks --connect <ip:port>

# Run FingerprintsKtTest for all 7 fork apps (without modifying app/src/test/)
./gradlew :app:testForkFingerprints
# Summarize fork fingerprint report
python .agents/skills/merge-upstream-patches/scripts/summarize_fingerprints.py app/build/reports/fingerprints/testForkFingerprints.json --details
# Run SettingsSchemaTest
./gradlew :app:testDebugUnitTest --tests io.github.nexalloy.SettingsSchemaTest

# Run device runtime smoke test (force-stop -> launch -> scan logcat; excludes line by default unless --apps line; allowlists 3 expected legacy fallback fingerprints)
python scripts/fork_smoke_test.py smoke --connect <ip:port>

# Update submodules to pinned commits
git submodule update --init --recursive
```

## Routine Upstream Synchronization
> **Autonomous Execution**: When the user provides an upstream commit link or asks to sync upstream, execute the entire 5-step pipeline automatically from start to finish without pausing for confirmation unless an unresolvable merge conflict arises.

1. **Fetch & Merge**:
   ```bash
   git fetch upstream && git merge upstream/main --no-edit
   ```
   *Resolve conflicts surgically; keep fork customizations intact. Keep fork `release.yml`; drop upstream `release-pr.yml`.*
2. **Update Submodules**:
   ```bash
   git submodule update --init --recursive
   ```
3. **Verify Build**:
   ```bash
   ./gradlew assembleDebug
   ```
4. **Tag Incremental Release**:
   ```bash
   git tag -a v1.0.X-test -m "v1.0.X-test"
   ```
   *Increment `X` from the latest `v1.0.*-test` tag (e.g. `v1.0.55-test` -> `v1.0.56-test`).*
5. **Push to Origin**:
   ```bash
   git push origin main && git push origin <tag>
   ```

## Git & GPG Guidelines
- **Remotes**: `origin` is user fork (`https://github.com/wuc656/NexAlloy`); `upstream` is `https://github.com/NexAlloy/NexAlloy.git`.
- **Signed Commits**: All commits must be GPG signed (`git commit -S`).
- **Loopback Priming** (for automated or non-interactive sessions to avoid GUI pinentry timeouts):
  ```python
  import subprocess as s
  s.Popen(['gpg', '--batch', '--yes', '--passphrase-fd', '0', '--pinentry-mode', 'loopback', '-s', '--output', 'NUL'], stdin=s.PIPE).communicate(b'<PASSPHRASE>')
  s.run(['git', 'commit', ...])
  ```

## Development Guidelines
- **Error Handling**: Wrap non-universal or variant-dependent hooks in `runCatching`.
- **DexKit Fingerprints**: Keep string matchers and method signatures strict and narrow to avoid false-positive matches.
- **DexKit Type Names vs JNI Descriptors**: `MethodData.returnTypeName`, `paramTypeNames`, and `FieldData.typeName` return **Java dotted names** (e.g. `"X.06yp"`, `"java.lang.String"`, `"void"`, `"boolean"`), never JNI `"L...;"` descriptors (only `Fingerprint(...)` compat wrappers accept `"L...;"` / `"V"` / `"Z"`). Never filter `MethodData.returnTypeName.startsWith("L")`.
- **DexKit `ClassMatcher` Multi-`addMethod` Semantics**: Multiple `addMethod { ... }` blocks inside `findClass { matcher { ... } }` require matching **distinct** methods on that class. When multiple constraints (such as method name/signature + string literal) target the **same** method, put them in a single `addMethod` or query `findMethod` directly and read `.declaredClass`.
- **DexKit 32-bit Numeric Literals**: Large 32-bit negative int hash literals (e.g. `0xdffbfb58`) may be decoded as float constants in Dalvik `const` opcodes; prefer structural class/field/method anchors (`GraphQLStory`, enum fields, `LiveTreeJNI.*ByHashCode` call shapes, or `InstructionData.literal`) verified against real DEX bytecode.
- **Version-Specific Fingerprint Gating**: Gate legacy-only `Fingerprint` objects with `@RequireAppVersion(maxVersion = "...")` (matching exact dot-segment count of target `versionName`, e.g. 5 segments `585.99.99.99.99` for Meta apps) or throw `FingerprintNotApplicableException(...)` inside `find*Direct` / `find*ListDirect` when a version branch does not apply (`FingerprintsKtTest` records it as `"skipped"` and runtime `runCatching` safely ignores it).
- **ADB Daemon Session Rule**: In sandboxed shells where background daemons terminate per command, chain `adb connect <ip:port>` and `adb` operations (`install`, `pull`, `logcat`) inside the **same** shell invocation.

Never stage or commit new test files or test cases. Delete temporary tests after verification.

Do not fix upstream bugs.
