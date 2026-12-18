---
name: patch-telegram
description: Develop, debug, and verify NexAlloy R8-resilient DexKit fingerprints and Xposed hooks for Telegram (org.telegram.messenger), covering sponsored channel messages, video ads, global search sponsored peers, and cached promo proxy channels.
---

# Patch Telegram (`org.telegram.messenger`)

Develop, debug, and verify NexAlloy's Telegram ad-blocking hooks and R8-resilient DexKit finders.

## Scope & Sources

- **Package**: `org.telegram.messenger` (e.g. `13.4.6`).
- **Local code**: `app/src/main/java/io/github/nexalloy/morphe/telegram/` (`TelegramHook.kt`, `ads/Fingerprints.kt`, `ads/HideAdsPatch.kt`, `ads/HideSponsoredProxyPatch.kt`).
- **Upstream reference**: [SysAdminDoc/HushTelegram](https://github.com/SysAdminDoc/HushTelegram).

## R8 Full-Obfuscation Architecture (Telegram 13.2+ / 13.4.6+)

- Release builds heavily R8-obfuscate core classes (`MessagesController` -> `Lx87;`, `MessagesController$DialogFilter` -> `Ld87;`, `AccountInstance` -> `Lh5;`, `DialogsSearchAdapter` -> `Lfh3;`) and field/method names (`promoDialog` -> `s2`, `promoDialogType` -> `v2`, `getSponsoredMessages` -> `N1`, `sortDialogs` -> `j5`).
- **What survives R8**: `org.telegram.tgnet.TLRPC$*` network schema types (`TL_messages_getSponsoredMessages`, `TL_contacts_getSponsoredPeers`, `TLRPC$Dialog`, `TLRPC$Chat`), `org.telegram.messenger.video.VideoAds.load()V`, and string constants (`"proxy_secret"`).
- **Critical rule**: Never hardcode `org.telegram.messenger.MessagesController`, `DialogFilter`, or field names like `promoDialog` / `isLeftPromoChannel`. Always resolve from `TLRPC$*` construction and instruction shapes.

## Bytecode-Shape Resolution Chain (`telegram/ads/Fingerprints.kt`)

1. **`getSponsoredMessagesMethod` -> `messagesControllerClass`**: Non-static `(long) -> <non-void, non-boolean>` constructing `TL_messages_getSponsoredMessages`; `.declaredClass!!` yields `MessagesController`.
2. **`findSortDialogsWithIndices()`**: Scans `messagesControllerClass` `(1-arg) -> void` methods calling `ArrayList.add(int, Object)` for the 9-instruction cached-proxy reinsertion window (`IGET_OBJECT Dialog` [add-6], `IF_EQZ`, `IGET_BOOLEAN` [add-4], `IF_EQZ`, `IGET_OBJECT ArrayList` [add-2], `const 0` [add-1], `ArrayList.add` [add], `const -2` [add+1], `IGET_OBJECT Dialog` [add+2]), yielding `sortDialogsMethod`, `promoDialogField`, and `isLeftPromoChannelField`.
3. **`promoDialogTypeField`**: Tries `"promoDialogType"`, otherwise scans `"proxy_secret"` method on `MessagesController` for `IGET int` + branch + `IGET_OBJECT String`.
4. **`dialogFilterIncludesMethods` & `accountGetMessagesControllerMethod`**: Extracts `(AccountInstance, long, TLRPC$Dialog[, boolean]) -> boolean` callees from `sortDialogsMethod` (supporting 13.3.1+ trailing boolean), then locates `AccountInstance -> MessagesController` 0-arg getter.
5. **Video & Search Ads**: `VideoAdsLoadFingerprint` (`VideoAds.load()V`) -> `DO_NOTHING`; `SearchSponsoredPeersFingerprint` (`(int, String)V` constructing `TL_contacts_getSponsoredPeers`) drops only sponsored-peer requests in `ConnectionsManager.sendRequest` without breaking normal global search.

## Verification & Runtime Debugging

1. Pull `base.apk` from device as `app/binaries/fork_verify/org.telegram.messenger-<ver>.apk`.
2. Temporarily map `"org.telegram.messenger" -> "telegram"` in `FingerprintTestReport.appFor`, run `./gradlew :app:testDebugUnitTest --tests io.github.nexalloy.FingerprintsKtTest --console=plain`, and verify all 11 finders match.
3. Clean up `app/src/test/` (`git checkout -- app/src/test/`) and pulled APK/temp files before committing.
4. Runtime debug: `adb shell am force-stop org.telegram.messenger` and check `adb logcat -d | Select-String "Telegram"`.
