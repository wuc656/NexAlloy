package io.github.nexalloy.morphe.line.navigation

import android.app.Activity
import app.morphe.extension.shared.Logger
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import io.github.nexalloy.FingerprintNotApplicableException
import io.github.nexalloy.morphe.Opcode
import io.github.nexalloy.morphe.findClassDirect
import io.github.nexalloy.morphe.findFieldDirect
import io.github.nexalloy.morphe.findMethodDirect
import io.github.nexalloy.morphe.opcodeEnum
import io.github.nexalloy.morphe.strings
import io.github.nexalloy.patch
import java.util.Collections

private const val MAIN_TAB_ENUM = "jp.naver.line.android.activity.main.a"
private const val VOOM_ACTIVITY = "com.linecorp.line.timeline.notification.impl.activity.LineVoomActivity"

val lineMainTabListMethod = findMethodDirect {
    findMethod {
        matcher {
            returnType = "java.util.List"
            addUsingField {
                declaredClass(MAIN_TAB_ENUM)
                name = "NEWS"
            }
            addUsingField {
                declaredClass(MAIN_TAB_ENUM)
                name = "NEWS_ROW"
            }
        }
    }.single()
}

val lineVoomSchemeHandlerMethod = findMethodDirect {
    findMethod {
        matcher {
            paramTypes("android.content.Context", "java.lang.String", null)
            strings("hashtaglist", "deleteCache")
        }
    }.single()
}

val lineVoomNotHandledField = findFieldDirect {
    val code = lineVoomSchemeHandlerMethod().instructions.toList()
    val idx = code.indices.first { i ->
        code[i].opcodeEnum == Opcode.SGET_OBJECT &&
            code.getOrNull(i + 1)?.opcodeEnum == Opcode.RETURN_OBJECT
    }
    code[idx].fieldRef!!
}

val lineVoomActivityClass = findClassDirect {
    findClass {
        matcher {
            className(VOOM_ACTIVITY)
        }
    }.singleOrNull() ?: throw FingerprintNotApplicableException("$VOOM_ACTIVITY not present in this build")
}

private object LineTabFilter {
    private val hiddenNames = Collections.synchronizedSet(mutableSetOf<String>())

    @Volatile
    private var hooked = false

    fun hideTabs(vararg enumNames: String, hook: () -> Unit) {
        hiddenNames.addAll(enumNames)
        if (!hooked) {
            hooked = true
            runCatching(hook)
        }
    }

    fun filterResult(list: Any?): MutableList<Any?>? {
        if (list !is List<*> || hiddenNames.isEmpty()) return null
        val filtered = ArrayList<Any?>(list.size)
        var removed = false
        for (item in list) {
            val name = (item as? Enum<*>)?.name
            if (name != null && name in hiddenNames) {
                removed = true
                Logger.printDebug { "LINE Navigation: Hid tab $name" }
            } else {
                filtered.add(item)
            }
        }
        return if (removed) filtered else null
    }
}

private fun installTabHook(hookMethod: () -> java.lang.reflect.Method, vararg tabNames: String) {
    LineTabFilter.hideTabs(*tabNames) {
        val target = hookMethod()
        XposedBridge.hookMethod(target, object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam) {
                val filtered = LineTabFilter.filterResult(param.result) ?: return
                param.result = filtered
            }
        })
    }
}

val HideLineVoomTab = patch(
    name = "Hide VOOM tab & disable VOOM",
    description = "Removes the VOOM tab from the bottom bar and closes standalone VOOM feeds/deep links.",
    use = false
) {
    installTabHook({ ::lineMainTabListMethod.method }, "TIMELINE")

    // Intercept line://home/* VOOM scheme handler
    runCatching {
        val handlerMethod = ::lineVoomSchemeHandlerMethod.method
        val notHandled = ::lineVoomNotHandledField.field.apply { isAccessible = true }.get(null)
        XposedBridge.hookMethod(handlerMethod, object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                if (notHandled != null) {
                    Logger.printDebug { "LINE DisableVoom: Blocked VOOM deep link" }
                    param.result = notHandled
                }
            }
        })
    }

    // Close standalone LineVoomActivity immediately after super.onCreate
    runCatching {
        val voomActivity = ::lineVoomActivityClass.clazz
        val onCreate = voomActivity.getMethod("onCreate", android.os.Bundle::class.java)
        XposedBridge.hookMethod(onCreate, object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam) {
                Logger.printDebug { "LINE DisableVoom: Finishing LineVoomActivity" }
                (param.thisObject as? Activity)?.finish()
            }
        })
    }
}

val HideLineTodayTab = patch(
    name = "Hide LINE TODAY tab",
    description = "Removes the LINE TODAY (News) tab from the bottom bar.",
    use = false
) {
    installTabHook({ ::lineMainTabListMethod.method }, "NEWS", "NEWS_ROW")
}

val HideLineShoppingTab = patch(
    name = "Hide LINE Shopping tab",
    description = "Removes the Shopping tab from the bottom bar (including Discover in Taiwan).",
    use = false
) {
    installTabHook({ ::lineMainTabListMethod.method }, "COMMERCE", "COMMERCE_TW")
}

val HideLineWalletTab = patch(
    name = "Hide LINE Wallet tab",
    description = "Removes the Wallet (LINE Pay) tab from the bottom bar.",
    use = false
) {
    installTabHook({ ::lineMainTabListMethod.method }, "MINI", "WALLET")
}
