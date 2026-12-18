---
name: patch-instagram
description: Develop, debug, and verify NexAlloy DexKit fingerprints and Xposed hooks for Instagram (com.instagram.android), covering Redex/Pando LiveTreeJNI Media models, injected feed ads, ad pivots, and comment-sheet ad suppression.
---

# Patch Instagram (`com.instagram.android`)

Develop, debug, and verify NexAlloy's Instagram ad-blocking hooks and DexKit finders.

## Scope & Sources

- **Package**: `com.instagram.android` (5-part `versionName`, e.g. `459.0.0.47.68`).
- **Local code**: `app/src/main/java/io/github/nexalloy/morphe/instagram/ads/` (`Fingerprints.kt`, `HideAdsPatch.kt`).
- **Upstream reference**: [SysAdminDoc/HushGram](https://github.com/SysAdminDoc/HushGram).

## Redex + Pando `LiveTreeJNI` Architecture

- `com.instagram.feed.media.Media` kept its class name through `<=457` and became Redex-obfuscated (`LX/06ym;`) in `458+`.
- `mediaModelClass` resolves dynamically via `"XDTMediaDict"` passed into `com.instagram.pando.livetree.LiveTreeJNI.create(...)` inside `<init>`.
- `INJECTED_HASH = "injected".hashCode().toLong()` identifies server-embedded sponsored metadata in Pando/LiveTree refresh helpers.

## Key Hook Invariants & Version Breakpoints (Verified through 459.0)

- **Client Ad Injector**:
  - `adInjectorFingerprint` (`"cross_surface_duplicate_ad"`, `"Is ad pod"`, static 3-arg `boolean`) -> `XC_MethodReplacement.returnConstant(false)`.
- **Parsed Feed Items** (`feedItemParserFingerprint` + `"injected"` ad details):
  - Drops ad pivots (`INTENT_AWARE_AD_PIVOT`, `STAND_ALONE_MULTI_AD_PIVOT` enum check) and posts carrying non-null `"injected"` details.
  - `<=457`: `mediaAdDetailsGetter` (0-arg non-static getter on `mediaModelClass` using `INJECTED_HASH`), **excluding** `String` tracking-token getters added in `454+` (`!in PRIMITIVE_OR_STRING_TYPES`). Throws `FingerprintNotApplicableException` on `458+`.
  - `458+`: Ad details moved to two-hop held fields (`mediaAdDetailsHolderField` -> `mediaAdDetailsValueField`, e.g. `LX/06ym;->A09:LX/09am;` -> `LX/09am;->A2t:LX/09af;`), resolved in `findHeldAdDetailsFields()` from static `(Media, int[])V` / `(Media, int)V` refresh helpers (`at - 8` pre-ask `IGET_OBJECT` holder scan, `at + 40` post-ask `IPUT_OBJECT` value scan).
- **Comment-Sheet Ads**:
  - `commentAdsBundleWriters` (`"CommentThreadFragment.PERMALINK_ENABLED"`, `"CommentThreadFragment.INTENT_EXTRA_MEDIA_IS_CAROUSEL_BUMPED_POST"`) locates comment settings (`LX/0W3e;`), sets `commentAdsFlagField` (`enable_comment_ads`) to `false` in all constructors, and clears `commentCardTypeFields` (`ad_card_type`, `organic_card_type`) via `scopedHook`.

## Verification & Runtime Debugging

1. Pull `base.apk` from device as `app/binaries/fork_verify/com.instagram.android-<ver>.apk`.
2. Temporarily map `"com.instagram.android" -> "instagram"` in `FingerprintTestReport.appFor`, run `./gradlew :app:testDebugUnitTest --tests io.github.nexalloy.FingerprintsKtTest --console=plain`, and confirm `AdInjectorFingerprint`, `FeedItemParserFingerprint`, `MediaModelClass`, `MediaAdDetailsHolderField`, `MediaAdDetailsValueField`, `CommentAdsBundleWriters`, `CommentAdsFlagField`, and `CommentCardTypeFields` all match (`MediaAdDetailsGetter` skipped on `458+`).
3. Clean up `app/src/test/` (`git checkout -- app/src/test/`) and pulled APK/temp files before committing.
4. Runtime debug: `adb shell am force-stop com.instagram.android` and inspect `adb logcat -d | Select-String "HushGram"`.
