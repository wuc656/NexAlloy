/*
 * Copyright 2026 HushTelegram contributors
 * https://github.com/SysAdminDoc/HushTelegram
 */
package io.github.nexalloy.morphe.telegram.ads

import app.morphe.extension.shared.Logger
import de.robv.android.xposed.XC_MethodHook
import io.github.nexalloy.patch

private const val STASHED_LEFT_EXTRA = "hush_stashed_left"

val HideTelegramSponsoredProxy = patch(
    name = "Hide sponsored proxy channel",
    description = "Hides the sponsored channel added by an MTProto proxy from your chat list and folders without changing proxy settings.",
    use = true
) {
    val controllerClass = runCatching { ::messagesControllerClass.clazz }.getOrNull() ?: return@patch
    val dialogClass = runCatching { classLoader.loadClass("org.telegram.tgnet.TLRPC\$Dialog") }.getOrNull() ?: return@patch
    val chatClass = runCatching { classLoader.loadClass("org.telegram.tgnet.TLRPC\$Chat") }.getOrNull() ?: return@patch

    val promoDialogField = runCatching { ::promoDialogField.field.apply { isAccessible = true } }.getOrNull() ?: return@patch
    val isLeftPromoChannelField = runCatching { ::isLeftPromoChannelField.field.apply { isAccessible = true } }.getOrNull() ?: return@patch
    val promoDialogTypeField = runCatching { ::promoDialogTypeField.field.apply { isAccessible = true } }.getOrNull() ?: return@patch
    val getChatMethod = runCatching { ::getChatMethod.method.apply { isAccessible = true } }.getOrNull() ?: return@patch
    val accountGetControllerMethod = runCatching {
        ::accountGetMessagesControllerMethod.method.apply { isAccessible = true }
    }.getOrNull()
    val dialogIdField = runCatching { dialogClass.getField("id").apply { isAccessible = true } }.getOrNull() ?: return@patch
    val chatLeftField = runCatching { chatClass.getField("left").apply { isAccessible = true } }.getOrNull() ?: return@patch

    // 13.1.1 kept PROMO_TYPE_PROXY static field; 13.2+ inlined its constant (0).
    val proxyTypeValue = runCatching {
        controllerClass.getDeclaredField("PROMO_TYPE_PROXY").apply { isAccessible = true }.getInt(null)
    }.getOrDefault(0)

    fun isSponsoredProxyDialog(controller: Any, dialog: Any): Boolean = runCatching {
        if (promoDialogTypeField.getInt(controller) != proxyTypeValue) return@runCatching false
        val currentPromo = promoDialogField.get(controller) ?: return@runCatching false
        val dialogId = dialogIdField.getLong(dialog)
        if (dialogId >= 0L || dialogIdField.getLong(currentPromo) != dialogId) return@runCatching false
        val chat = getChatMethod.invoke(controller, java.lang.Long.valueOf(-dialogId)) ?: return@runCatching false
        chatLeftField.getBoolean(chat)
    }.getOrDefault(false)

    // 1. Prevent sortDialogs from reinserting cached sponsored proxy channel into allDialogs / folders
    runCatching {
        ::sortDialogsMethod.hookMethod(object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                val controller = param.thisObject ?: return
                val promoDialog = promoDialogField.get(controller) ?: return
                if (!isLeftPromoChannelField.getBoolean(controller)) return
                if (isSponsoredProxyDialog(controller, promoDialog)) {
                    isLeftPromoChannelField.setBoolean(controller, false)
                    param.setObjectExtra(STASHED_LEFT_EXTRA, true)
                    Logger.printDebug { "Telegram: Suppressed cached sponsored proxy dialog in sortDialogs" }
                }
            }

            override fun afterHookedMethod(param: MethodHookParam) {
                if (param.getObjectExtra(STASHED_LEFT_EXTRA) == true) {
                    val controller = param.thisObject ?: return
                    runCatching { isLeftPromoChannelField.setBoolean(controller, true) }
                }
            }
        })
    }

    // 2. Hide sponsored proxy dialog from custom DialogFilter folder rebuilds
    runCatching {
        val includesHook = object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam) {
                if (param.result != true) return
                val account = param.args?.getOrNull(0) ?: return
                val controller = accountGetControllerMethod?.let { m ->
                    runCatching { m.invoke(account) }.getOrNull()
                } ?: return
                val dialog = param.args.getOrNull(2) ?: return
                if (isSponsoredProxyDialog(controller, dialog)) {
                    Logger.printDebug { "Telegram: Hid sponsored proxy channel from DialogFilter folder" }
                    param.result = false
                }
            }
        }
        ::dialogFilterIncludesMethods.dexMethodList.forEach { method ->
            runCatching { method.hookMethod(includesHook) }
        }
    }
}
