package io.github.nexalloy.morphe.facebook.misc

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import app.morphe.extension.shared.Logger
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import io.github.nexalloy.morphe.facebook.settings.FacebookSettings
import io.github.nexalloy.patch

private val IN_APP_BROWSER_CLASSES = listOf(
    "com.facebook.browser.litev2.lite.BrowserLiteDIActivity",
    "com.facebook.browser.lite.BrowserLiteActivity"
)

private val INTERNAL_HOSTS = arrayOf(
    "facebook.com",
    "fb.com",
    "messenger.com",
    "meta.com"
)

private fun isWebUrl(uri: Uri): Boolean {
    val scheme = uri.scheme
    return scheme == "http" || scheme == "https"
}

private fun isInternalHost(host: String?): Boolean {
    if (host == null) return false
    val lower = host.lowercase()
    return INTERNAL_HOSTS.any { domain -> lower == domain || lower.endsWith(".$domain") }
}

private fun unwrapLinkShim(uri: Uri): Uri {
    if (uri.isOpaque || !isInternalHost(uri.host)) return uri
    val wrapped = uri.getQueryParameter("u") ?: return uri
    val target = runCatching { Uri.parse(wrapped) }.getOrNull() ?: return uri
    return if (isWebUrl(target)) target else uri
}

private fun redirectIfExternal(activity: Activity?, intent: Intent?): Boolean {
    if (activity == null || intent == null) return false
    if (!FacebookSettings.isEnabled(FacebookSettings.KEY_EXTERNAL_BROWSER, false)) return false

    val uri = intent.data ?: return false
    if (!isWebUrl(uri)) return false

    val target = unwrapLinkShim(uri)
    if (isInternalHost(target.host)) return false

    return runCatching {
        val view = Intent(Intent.ACTION_VIEW, target).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        activity.startActivity(view)
        activity.finish()
        Logger.printDebug { "OpenLinksInExternalBrowser: Redirected external link" }
        true
    }.getOrDefault(false)
}

val OpenLinksInExternalBrowser = patch(
    name = "Open links in external browser",
    description = "Opens outbound web links in your default browser instead of Facebook's in-app browser.",
) {
    IN_APP_BROWSER_CLASSES.forEach { className ->
        val clazz = runCatching { classLoader.loadClass(className) }.getOrNull() ?: return@forEach

        runCatching {
            val onCreate = clazz.getDeclaredMethod("onCreate", Bundle::class.java)
            XposedBridge.hookMethod(onCreate, object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    val activity = param.thisObject as? Activity ?: return
                    redirectIfExternal(activity, activity.intent)
                }
            })
        }

        runCatching {
            val onNewIntent = clazz.getDeclaredMethod("onNewIntent", Intent::class.java)
            XposedBridge.hookMethod(onNewIntent, object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    val activity = param.thisObject as? Activity ?: return
                    val intent = param.args.getOrNull(0) as? Intent
                    if (redirectIfExternal(activity, intent)) {
                        param.result = null
                    }
                }
            })
        }
    }
}
