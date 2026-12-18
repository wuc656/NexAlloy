package io.github.nexalloy.morphe.facebook.reels

import android.app.Activity
import android.content.pm.PackageManager
import android.os.Build
import app.morphe.extension.shared.Logger
import de.robv.android.xposed.XC_MethodHook
import io.github.nexalloy.morphe.facebook.settings.FacebookSettings
import io.github.nexalloy.morphe.findMethodDirect
import io.github.nexalloy.morphe.findMethodListDirect
import io.github.nexalloy.morphe.strings
import io.github.nexalloy.patch

/**
 * ReelsPipUtil's main PiP eligibility check (`(Activity, ...) -> boolean` calling PackageManager.hasSystemFeature).
 */
val fbReelsPipCheckMethod = findMethodDirect {
    val utilClass = findClass {
        matcher {
            addMethod {
                strings("fb_shorts_viewer_pip")
            }
        }
    }.single()

    utilClass.methods.single { m ->
        m.returnTypeName == "boolean" &&
            m.paramTypeNames.firstOrNull() == "android.app.Activity" &&
            m.invokes.any {
                it.declaredClassName == "android.content.pm.PackageManager" &&
                    it.name == "hasSystemFeature"
            }
    }
}

/**
 * Surface gates guarding Reels tab / VideoHome PiP eligibility:
 * 1) Reels tab arming step's static 1-arg surface gate (`LX/06sy;.A01`)
 * 2) VideoHome `shouldEnablePipForCurrentSurface(...)` if present
 */
val fbReelsPipSurfaceGateMethods = findMethodListDirect {
    val results = mutableListOf<org.luckypray.dexkit.result.MethodData>()

    val tabArm = findMethod {
        matcher {
            returnType = "void"
            strings("ai_styles_drafts", "ai_styles_receiver")
        }
    }.firstOrNull()
    tabArm?.invokes?.firstOrNull { ref ->
        ref.declaredClassName == tabArm.declaredClassName &&
            ref.returnTypeName == "boolean" &&
            ref.paramTypeNames.size == 1 &&
            ref.paramTypeNames[0] != "android.app.Activity"
    }?.let { results += it }

    findMethod {
        matcher {
            name = "shouldEnablePipForCurrentSurface"
            returnType = "boolean"
        }
    }.forEach { results += it }

    results.distinctBy { it.descriptor }
}

val ReelsPip = patch(
    name = "Reels picture-in-picture",
    description = "Keeps vertical reels playing in a small window when leaving Facebook from the Reels tab (Android 12+).",
) {
    runCatching {
        ::fbReelsPipCheckMethod.hookMethod(object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                if (!FacebookSettings.isEnabled(FacebookSettings.KEY_REELS_PIP, true)) return
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
                val activity = param.args?.firstOrNull() as? Activity ?: return
                val hasFeature = runCatching {
                    activity.packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)
                }.getOrDefault(false)
                if (hasFeature) {
                    Logger.printDebug { "ReelsPip: Enabled Reels PiP eligibility check" }
                    param.result = true
                }
            }
        })
    }

    runCatching {
        val gateHook = object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                if (!FacebookSettings.isEnabled(FacebookSettings.KEY_REELS_PIP, true)) return
                Logger.printDebug { "ReelsPip: Enabled Reels PiP surface gate" }
                param.result = true
            }
        }
        ::fbReelsPipSurfaceGateMethods.dexMethodList.forEach { method ->
            runCatching { method.hookMethod(gateHook) }
        }
    }
}
