package io.github.nexalloy.morphe.facebook.settings

import android.app.Activity
import android.content.Context
import android.view.View
import android.view.ViewGroup
import app.morphe.extension.shared.Logger
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import io.github.nexalloy.PatchExecutor
import io.github.nexalloy.morphe.findMethodDirect
import io.github.nexalloy.morphe.strings
import java.lang.ref.WeakReference

private const val WORDMARK_NAV_BAR = "com.facebook.navigation.navbar.legacy.search.WordmarkNavigationBar"
private const val NAVIGATION_BAR = "com.facebook.navigation.navbar.NavigationBar"
private const val CREATE_WORDMARK_VIEW = "WordmarkNavigationBar#createWordmarkView"

val fbWordmarkCreateViewMethod = findMethodDirect {
    findMethod {
        matcher {
            declaredClass(WORDMARK_NAV_BAR)
            strings(CREATE_WORDMARK_VIEW)
        }
    }.single()
}

object FacebookSettingsHook {
    private var currentActivity: WeakReference<Activity>? = null

    fun initialize(executor: PatchExecutor) {
        val classLoader = executor.classLoader
        FacebookSettings.initRemote(executor.xposed.getRemotePreferences(executor.lpparam.packageName))
        Logger.printInfo { "FacebookSettingsHook: initializing with classLoader: $classLoader" }

        // 1. Hook Application / Activity Lifecycle to keep track of current Activity
        runCatching {
            val appClass = classLoader.loadClass("com.facebook.katana.app.FacebookApplication")
            XposedBridge.hookAllMethods(appClass, "onCreate", object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    val app = param.thisObject as? Context ?: return
                    FacebookSettings.init(app)
                    Logger.printInfo { "Hushfacebook initialized in FacebookApplication" }
                }
            })
        }.onFailure {
            Logger.printException({ "Failed to hook FacebookApplication.onCreate" }, it)
        }

        runCatching {
            val activityClass = classLoader.loadClass("com.facebook.katana.activity.FbMainTabActivity")
            XposedBridge.hookAllMethods(activityClass, "onResume", object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    val activity = param.thisObject as? Activity ?: return
                    currentActivity = WeakReference(activity)
                    FacebookSettings.init(activity)
                    Logger.printInfo { "Hushfacebook tracked FbMainTabActivity onResume: $activity" }
                }
            })
        }.onFailure {
            Logger.printException({ "Failed to hook FbMainTabActivity.onResume" }, it)
        }

        // 2. Attach long-press listener on WordmarkNavigationBar logo view and NavigationBar
        with(executor) {
            runCatching {
                ::fbWordmarkCreateViewMethod.hookMethod(object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        val bar = (param.thisObject as? ViewGroup)
                            ?: (param.args?.firstOrNull { it is ViewGroup } as? ViewGroup)
                            ?: return
                        attachLogoLongClickListener(bar)
                        if (bar.childCount > 0) {
                            attachLogoLongClickListener(bar.getChildAt(0))
                        }
                    }
                })
            }.onFailure {
                Logger.printException({ "Failed to hook WordmarkNavigationBar" }, it)
            }
        }

        runCatching {
            val navBarClass = classLoader.loadClass(NAVIGATION_BAR)
            XposedBridge.hookAllConstructors(navBarClass, object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    val navBar = param.thisObject as? View ?: return
                    attachLogoLongClickListener(navBar)
                }
            })
        }.onFailure {
            Logger.printException({ "Failed to hook NavigationBar constructors" }, it)
        }
    }

    private fun attachLogoLongClickListener(logoView: View) {
        logoView.isLongClickable = true
        logoView.setOnLongClickListener { v ->
            val act = currentActivity?.get() ?: (v.context as? Activity)
            Logger.printInfo { "Logo long-clicked! act: $act" }
            if (act != null && !act.isFinishing && !act.isDestroyed) {
                Logger.printInfo { "Opening Hushfacebook Settings from Logo Long-Press" }
                FacebookSettingsDialog.show(act)
                true
            } else {
                false
            }
        }
    }
}
