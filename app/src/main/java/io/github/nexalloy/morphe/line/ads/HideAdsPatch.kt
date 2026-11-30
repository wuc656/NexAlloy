package io.github.nexalloy.morphe.line.ads

import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import app.morphe.extension.shared.Logger
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import io.github.nexalloy.morphe.findClassDirect
import io.github.nexalloy.morphe.findMethodDirect
import io.github.nexalloy.morphe.findMethodListDirect
import io.github.nexalloy.morphe.strings
import io.github.nexalloy.patch

private val AD_VIEW_CLASSES = listOf(
    "com.linecorp.line.ladsdk.ui.common.view.lifecycle.LadAdView",
    "com.linecorp.line.ladsdk.ui.v2.common.lifecycle.LyadAdView"
)

private val SMART_CHANNEL_KEY_STRINGS = arrayOf("ad_smartch_base_view")

val lineSmartChannelControllerClass = findClassDirect {
    findMethod {
        matcher {
            name = "<init>"
            returnType = "void"
            paramCount = 5
            paramTypes("android.widget.FrameLayout", null, null, null, null)
            addInvoke {
                name = "inflate"
            }
        }
    }.first { m ->
        // Prefer controller taking FrameLayout and Inflate-related calls with LayoutInflater
        m.invokes.any { it.declaredClassName == "android.view.LayoutInflater" && it.name == "inflate" }
    }.let { m ->
        findClass { matcher { className(m.declaredClassName) } }.single()
    }
}

val lineGetBannersRecvMethod = findMethodDirect {
    findMethod {
        matcher {
            returnType = "java.lang.Object"
            paramTypes("java.lang.Object")
            strings("getBanners", "getBanners failed: unknown result")
        }
    }.single()
}

val lineGetPrefetchableBannersRecvMethod = findMethodDirect {
    findMethod {
        matcher {
            returnType = "java.lang.Object"
            paramTypes("java.lang.Object")
            strings("getPrefetchableBanners", "getPrefetchableBanners failed: unknown result")
        }
    }.single()
}

val lineTrackingManagerTaskMethod = findMethodDirect {
    val taskClass = findClass {
        matcher {
            addMethod {
                strings("TrackingManagerTask")
            }
        }
    }
    taskClass.firstNotNullOf { cls ->
        cls.methods.firstOrNull { m ->
            m.returnTypeName == "void" &&
                m.paramTypeNames.isEmpty() &&
                m.invokes.any {
                    it.declaredClassName == "java.util.concurrent.atomic.AtomicReference" &&
                        it.name == "compareAndSet"
                }
        }
    }
}

private fun collapseView(view: View) {
    val lp = view.layoutParams
    if (lp != null) {
        lp.height = 0
        view.layoutParams = lp
    }
    view.visibility = View.GONE
}

val HideLineAdViews = patch(
    name = "Hide LINE ad views",
    description = "Hides LINE display ads: LINE Ads banners and the Smart Channel chat-list banner.",
    use = true
) {
    // 1. LadAdView & LyadAdView onAttachedToWindow -> height = 0 + GONE
    AD_VIEW_CLASSES.forEach { className ->
        runCatching {
            val clazz = classLoader.loadClass(className)
            val method = clazz.getMethod("onAttachedToWindow")
            XposedBridge.hookMethod(method, object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    val view = param.thisObject as? View ?: return
                    collapseView(view)
                    Logger.printDebug { "LINE HideAdViews: Collapsed $className" }
                }
            })
        }
    }

    // 2. Smart Channel banner host FrameLayout
    runCatching {
        val controllerClass = ::lineSmartChannelControllerClass.clazz
        XposedBridge.hookAllConstructors(controllerClass, object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam) {
                val host = param.args?.getOrNull(0) as? FrameLayout ?: return
                host.visibility = View.GONE
                Logger.printDebug { "LINE HideAdViews: Hid Smart Channel host FrameLayout" }
            }
        })
    }
}

val RemoveLineBannerAds = patch(
    name = "Remove LINE banner ads",
    description = "Stops LINE from loading Smart Channel banner ads via Thrift.",
    use = true
) {
    listOf(::lineGetBannersRecvMethod, ::lineGetPrefetchableBannersRecvMethod).forEach { prop ->
        runCatching {
            prop.hookMethod(object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    Logger.printDebug { "LINE RemoveBannerAds: Returned null for ${prop.name}" }
                    param.result = null
                }
            })
        }
    }
}

val BlockLineAnalytics = patch(
    name = "Block LINE analytics",
    description = "Stops LINE from initializing the UTS usage analytics logger (uts-front.line-apps.com).",
    use = false
) {
    runCatching {
        ::lineTrackingManagerTaskMethod.hookMethod(object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                Logger.printDebug { "LINE BlockAnalytics: Skipped TrackingManagerTask" }
                param.result = null
            }
        })
    }
}
