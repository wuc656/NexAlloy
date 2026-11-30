package io.github.nexalloy.morphe.facebook.reels

import app.morphe.extension.shared.Logger
import io.github.nexalloy.morphe.facebook.settings.FacebookSettings
import io.github.nexalloy.morphe.findMethodDirect
import io.github.nexalloy.morphe.strings
import io.github.nexalloy.patch
import io.github.nexalloy.scopedHook

val fbReelsPipTabArmHelperMethod = findMethodDirect {
    val tabArm = findMethod {
        matcher {
            returnType = "void"
            strings("ai_styles_drafts", "ai_styles_receiver", "fb_shorts_viewer")
        }
    }.single()
    tabArm.invokes.last {
        it.declaredClassName == tabArm.declaredClassName &&
            it.returnTypeName == "boolean" &&
            it.paramTypeNames.size == 1
    }
}

val fbReelsPipPlayArmMethod = findMethodDirect {
    findMethod {
        matcher {
            returnType = "void"
            strings("VideoHomeDataControllerImpl.onLeaveFbShortsAdsView", "UNIFIED_PLAYER_VDD_IN_WARION")
        }
    }.single()
}

val fbReelsPipSurfaceCheckMethods = io.github.nexalloy.morphe.findMethodListDirect {
    val tabArm = findMethod {
        matcher {
            returnType = "void"
            strings("ai_styles_drafts", "ai_styles_receiver", "fb_shorts_viewer")
        }
    }.single()
    val playArm = findMethod {
        matcher {
            returnType = "void"
            strings("VideoHomeDataControllerImpl.onLeaveFbShortsAdsView", "UNIFIED_PLAYER_VDD_IN_WARION")
        }
    }.single()

    fun org.luckypray.dexkit.result.MethodData.findSurfaceCheck(): org.luckypray.dexkit.result.MethodData? =
        invokes.lastOrNull {
            it.returnTypeName == "boolean" &&
                it.paramTypeNames.size == 3 &&
                it.paramTypeNames[1] == "kotlin.jvm.functions.Function0" &&
                it.paramTypeNames[2] == "kotlin.jvm.functions.Function0"
        }

    val results = mutableListOf<org.luckypray.dexkit.result.MethodData>()
    playArm.findSurfaceCheck()?.let { results += it }

    val tabHelperRef = tabArm.invokes.lastOrNull {
        it.declaredClassName == tabArm.declaredClassName &&
            it.returnTypeName == "boolean" &&
            it.paramTypeNames.size == 1
    }
    if (tabHelperRef != null) {
        val tabHelper = findMethod {
            matcher {
                declaredClass(tabHelperRef.declaredClassName)
                name = tabHelperRef.name
                returnType = "boolean"
                paramTypes(*tabHelperRef.paramTypeNames.toTypedArray())
            }
        }.singleOrNull()
        tabHelper?.findSurfaceCheck()?.let { results += it }
    }
    results.distinctBy { it.descriptor }
}

val ReelsPip = patch(
    name = "Reels picture-in-picture",
    description = "Keeps vertical reels playing in a small window when leaving Facebook from the Reels tab (Android 12+).",
) {
    runCatching {
        val checks = ::fbReelsPipSurfaceCheckMethods.dexMethodList
        if (checks.isEmpty()) return@runCatching
        val hook = scopedHook(checks.first().toMethod()) {
            before { param ->
                if (!FacebookSettings.isEnabled(FacebookSettings.KEY_REELS_PIP, true)) return@before
                Logger.printDebug { "ReelsPip: Enabled Reels PiP surface check" }
                param.result = true
            }
        }
        // Scope on play arm directly
        ::fbReelsPipPlayArmMethod.hookMethod(hook)

        // Scope on tab arm's helper
        ::fbReelsPipTabArmHelperMethod.hookMethod(hook)
    }
}
