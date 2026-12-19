---
name: patch-twitch
description: Develop, debug, and verify NexAlloy DexKit fingerprints and Xposed hooks for Twitch (tv.twitch.android.app), covering luminous HLS manifest proxy routing, NoAd singleton extraction for display ads, video ad eligibility spoofing, and audio ad blocking.
---

# Patch Twitch (`tv.twitch.android.app`)

Develop, debug, and verify NexAlloy's Twitch ad-blocking hooks and DexKit finders.

## Scope & Sources

- **Package**: `tv.twitch.android.app` (e.g. `32.5.0`).
- **Local code**: `app/src/main/java/io/github/nexalloy/morphe/twitch/` (`TwitchHook.kt`, `ads/Fingerprints.kt`, `ads/HideAdsPatch.kt`).
- **Upstream references**: [arandomhooman/hoomans-morphe-patches](https://github.com/arandomhooman/hoomans-morphe-patches) and [RookieEnough/De-Vanced](https://github.com/RookieEnough/De-Vanced).

## 4-Layer Ad Interception (Verified through 32.5.0)

1. **Live HLS Manifest Proxy (`BlockLiveAds`)**:
   - `LiveManifestUrlBuilderFingerprint`: 2-arg `invoke` containing `"usher.ttvnw.net"` and `"fast_bread"`.
   - Rewrites returned `Uri` to `https://as.luminous.dev/live/<channel>?allow_source=true&allow_audio_only=true&fast_bread=true&type=any&player=twitchweb`, extracting `<channel>` from `origUri.lastPathSegment` (`<channel>.m3u8`) with non-static `String` field fallback.
2. **Display Ads (`HideDisplayAds`)**:
   - `DisplayAdResponseParserFingerprint`: 2-arg parser containing `"failed to parse display ad response: "` and `"could not parse content type: "`.
   - `displayAdNoAdField`: Extracts the obfuscated `NoAd` static singleton (`SGET_OBJECT` where `typeName == declaredClassName` and superclass matches parser return type, e.g. `Lgs;->a:Lgs;`) from the HTTP 204 branch and returns it via `XC_MethodReplacement.returnConstant(noAdSingleton)`.
3. **Video Ads (`BlockVideoAds`)**:
   - `CheckAdEligibilityFingerprint`: 2-arg `<init>` of Kotlin data class containing `"EligibilityCheckCompleted(shouldRequestAd="`; forces `param.args[1] = false`.
4. **Audio Ads (`BlockAudioAds`)**:
   - `AudioAdsPlayerPlayFingerprint`: 0-arg `void` method containing `"tv.twitch.android.media.action.sendAudioAdsContext"` -> `XC_MethodReplacement.DO_NOTHING`.

## Verification & Runtime Debugging

1. Pull `base.apk` into `app/binaries/.fork/`: `python scripts/fork_smoke_test.py pull-apks --connect <ip:port> --apps twitch`
2. Run `./gradlew :app:testForkFingerprints --console=plain` and verify all 5 finders match in `app/build/reports/fingerprints/testForkFingerprints.json`.
3. Runtime debug: `python scripts/fork_smoke_test.py smoke --connect <ip:port> --apps twitch` and inspect `adb logcat -d | Select-String "Twitch:"`.
