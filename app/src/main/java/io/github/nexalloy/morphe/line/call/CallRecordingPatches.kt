package io.github.nexalloy.morphe.line.call

import app.morphe.extension.shared.Logger
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import io.github.nexalloy.morphe.findClassDirect
import io.github.nexalloy.morphe.findMethodDirect
import io.github.nexalloy.patch

private const val PREMIUM_CALL_GATE = "com.linecorp.voip2.feature.premiumcall.a"
private const val MEDIA_TYPE_CLASS = "com.linecorp.andromeda.core.session.constant.MediaType"

val lineCallRecordingLimitMethod = findMethodDirect {
    findMethod {
        matcher {
            name = "emit"
            addUsingNumber(3600000L)
            addUsingField { declaredClass(MEDIA_TYPE_CLASS); name = "AUDIO" }
            addUsingField { declaredClass(MEDIA_TYPE_CLASS); name = "AUDIO_VIDEO" }
        }
    }.single()
}

val lineRecordingExportRouterClass = findClassDirect {
    val uploadNetworkClass = findClass {
        matcher {
            superClass("java.lang.Enum")
            className("com.linecorp.voip2.", org.luckypray.dexkit.query.enums.StringMatchType.StartsWith)
        }
    }.first { cls ->
        cls.fields.any { it.name == "UNMETERED" } && cls.fields.any { it.name == "CONNECTED" }
    }.name

    findMethod {
        matcher {
            returnType = "java.lang.Enum"
            addUsingField { declaredClass(uploadNetworkClass); name = "UNMETERED" }
            addUsingField { declaredClass(uploadNetworkClass); name = "CONNECTED" }
        }
    }.single().let { m ->
        findClass { matcher { className(m.declaredClassName) } }.single()
    }
}

val UnlockLineCallRecording = patch(
    name = "Unlock LINE call recording & remove time limit",
    description = "Unlocks call recording without a paid plan (enable in LINE Labs) and removes the 60-minute limit.",
    use = false
) {
    runCatching {
        val gate = classLoader.loadClass(PREMIUM_CALL_GATE)
        listOf("d", "e").forEach { methodName ->
            runCatching {
                val m = gate.getDeclaredMethod(methodName)
                if (m.returnType == Boolean::class.javaPrimitiveType) {
                    XposedBridge.hookMethod(m, object : XC_MethodHook() {
                        override fun beforeHookedMethod(param: MethodHookParam) {
                            param.result = true
                        }
                    })
                }
            }
        }
    }

    runCatching {
        val mediaTypeClass = classLoader.loadClass(MEDIA_TYPE_CLASS)
        ::lineCallRecordingLimitMethod.hookMethod(object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                val arg = param.args?.getOrNull(0)
                if (mediaTypeClass.isInstance(arg)) {
                    Logger.printDebug { "LINE CallRecording: Suppressed recording time-limit stop event" }
                    param.result = null
                }
            }
        })
    }
}

val SaveLineCallRecordingsToDevice = patch(
    name = "Save LINE call recordings to device",
    description = "Saves finished call recordings to Movies/LINE on your phone instead of sharing to Keep Memo.",
    use = false
) {
    runCatching {
        val routerClass = ::lineRecordingExportRouterClass.clazz
        val destField = routerClass.declaredFields.firstOrNull { f ->
            f.type.isEnum && f.type.enumConstants?.any { (it as? Enum<*>)?.name == "DEVICE_STORAGE" } == true
        }?.apply { isAccessible = true } ?: return@runCatching

        @Suppress("UNCHECKED_CAST")
        val deviceStorage = destField.type.enumConstants?.firstOrNull {
            (it as? Enum<*>)?.name == "DEVICE_STORAGE"
        } ?: return@runCatching

        XposedBridge.hookAllConstructors(routerClass, object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam) {
                runCatching {
                    val cur = destField.get(param.thisObject) as? Enum<*>
                    if (cur?.name == "KEEP_MEMO") {
                        destField.set(param.thisObject, deviceStorage)
                        Logger.printDebug { "LINE CallRecording: Switched export destination to DEVICE_STORAGE" }
                    }
                }
            }
        })
    }
}
