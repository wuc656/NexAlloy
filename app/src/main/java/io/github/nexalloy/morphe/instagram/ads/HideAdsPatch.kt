package io.github.nexalloy.morphe.instagram.ads

import android.os.Bundle
import app.morphe.extension.shared.Logger
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XC_MethodReplacement
import de.robv.android.xposed.XposedBridge
import io.github.nexalloy.patch
import io.github.nexalloy.scopedHook
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.concurrent.ConcurrentHashMap

private class FeedItemFields(val postField: Field?, val kindField: Field?)

private val AD_PIVOT_UNITS = setOf("INTENT_AWARE_AD_PIVOT", "STAND_ALONE_MULTI_AD_PIVOT")

val HideInstagramAds = patch(
    name = "HushGram Hide ads",
    description = "Hides sponsored posts, reels, stories, and comment ads without leaving gaps (HushGram).",
) {
    // 1. Guard client-side ad injector
    runCatching {
        ::adInjectorFingerprint.hookMethod(XC_MethodReplacement.returnConstant(false))
    }

    // 2. Filter server-embedded sponsored posts and ad pivots from parsed feed items (Instagram 450+)
    val mediaClass: Class<*>? = runCatching { ::mediaModelClass.clazz }.getOrNull()
    val adDetailsMethod: Method? = runCatching { ::mediaAdDetailsGetter.method.apply { isAccessible = true } }.getOrNull()
    val adDetailsHolderField: Field? = if (adDetailsMethod == null) {
        runCatching { ::mediaAdDetailsHolderField.field.apply { isAccessible = true } }.getOrNull()
    } else null
    val adDetailsValueField: Field? = if (adDetailsMethod == null) {
        runCatching { ::mediaAdDetailsValueField.field.apply { isAccessible = true } }.getOrNull()
    } else null
    val itemFieldsCache = ConcurrentHashMap<Class<*>, FeedItemFields>()

    runCatching {
        ::feedItemParserFingerprint.hookMethod(object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam) {
                val item = param.result ?: return
                val fields = itemFieldsCache.computeIfAbsent(item.javaClass) { itemClass ->
                    val pf = itemClass.declaredFields.firstOrNull { f ->
                        !Modifier.isStatic(f.modifiers) && f.type == mediaClass
                    }?.apply { isAccessible = true }

                    val kf = itemClass.declaredFields.firstOrNull { f ->
                        !Modifier.isStatic(f.modifiers) && f.type.isEnum &&
                            runCatching {
                                val names = (f.type.enumConstants as? Array<*>)?.mapNotNull { (it as? Enum<*>)?.name }?.toSet().orEmpty()
                                AD_PIVOT_UNITS.all { it in names }
                            }.getOrDefault(false)
                    }?.apply { isAccessible = true }

                    FeedItemFields(pf, kf)
                }

                // Check if item kind is an ad pivot
                val kind = runCatching { fields.kindField?.get(item) as? Enum<*> }.getOrNull()
                if (kind != null && kind.name in AD_PIVOT_UNITS) {
                    Logger.printDebug { "HushGram: Dropped ${kind.name} item from parsed feed" }
                    param.result = null
                    return
                }

                // Check if item's Media post carries "injected" ad details
                val post = runCatching { fields.postField?.get(item) }.getOrNull()
                if (post != null) {
                    val details = when {
                        adDetailsMethod != null -> runCatching { adDetailsMethod.invoke(post) }.getOrNull()
                        adDetailsHolderField != null && adDetailsValueField != null -> runCatching {
                            adDetailsHolderField.get(post)?.let { holder -> adDetailsValueField.get(holder) }
                        }.getOrNull()
                        else -> null
                    }
                    if (details != null) {
                        Logger.printDebug { "HushGram: Dropped server-embedded sponsored post from parsed feed" }
                        param.result = null
                    }
                }
            }
        })
    }

    // 3a. Suppress comment sheet ad flag on comments settings initialization
    runCatching {
        val flagField = ::commentAdsFlagField.field.apply { isAccessible = true }
        val settingsClass = ::commentAdsFlagField.declaredClass
        XposedBridge.hookAllConstructors(settingsClass, object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam) {
                runCatching { flagField.setBoolean(param.thisObject, false) }
            }
        })
    }

    // 3b. Suppress "enable_comment_ads" when serialized into Bundle
    runCatching {
        val putBooleanMethod = Bundle::class.java.getMethod(
            "putBoolean",
            String::class.java,
            Boolean::class.javaPrimitiveType
        )
        ::commentAdsBundleWriters.dexMethodList.forEach { writer ->
            writer.hookMethod(
                scopedHook(putBooleanMethod) {
                    before { param ->
                        if (param.args.getOrNull(0) == "enable_comment_ads") {
                            param.args[1] = false
                            Logger.printDebug { "HushGram: Forced enable_comment_ads = false in Bundle" }
                        }
                    }
                }
            )
        }
    }

    // 3c. Clear shop/ad card fields above comments ("ad_card_type", "organic_card_type")
    runCatching {
        val cardFields = ::commentCardTypeFields.fieldList.onEach { it.isAccessible = true }
        cardFields.groupBy { it.declaringClass }.forEach { (ownerClass, fields) ->
            XposedBridge.hookAllConstructors(ownerClass, object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    fields.forEach { f ->
                        runCatching {
                            if (f.get(param.thisObject) != null) {
                                f.set(param.thisObject, null)
                                Logger.printDebug { "HushGram: Cleared comment sheet card field ${f.name}" }
                            }
                        }
                    }
                }
            })
        }
    }
}
