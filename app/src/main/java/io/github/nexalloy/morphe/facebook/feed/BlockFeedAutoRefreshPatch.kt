package io.github.nexalloy.morphe.facebook.feed

import app.morphe.extension.shared.Logger
import de.robv.android.xposed.XC_MethodHook
import io.github.nexalloy.morphe.facebook.settings.FacebookSettings
import io.github.nexalloy.morphe.findMethodDirect
import io.github.nexalloy.morphe.strings
import io.github.nexalloy.patch
import io.github.nexalloy.scopedHook
import java.lang.reflect.Modifier

private val AUTOMATIC_REASONS = setOf("onResume", "onAppForeground")
private const val SKIPPED_WARM_START = 2

val fbRefreshForRevisitMethod = findMethodDirect {
    findMethod {
        matcher {
            name = "refreshForRevisit"
        }
    }.single { m ->
        !Modifier.isAbstract(m.modifiers) &&
            m.paramTypeNames.size in 5..6 &&
            m.paramTypeNames.take(5) == listOf("boolean", "boolean", "boolean", "int", "java.lang.String") &&
            (m.returnTypeName == "boolean" || m.returnTypeName == "void")
    }
}

val fbWarmStartRefreshMethod = findMethodDirect {
    findMethod {
        matcher {
            returnType = "int"
            strings("maybeRefreshForWarmStart", "doHeadLoadOnEmptyFeed")
        }
    }.single { m ->
        !Modifier.isAbstract(m.modifiers) &&
            m.paramTypeNames.lastOrNull() == "java.lang.String"
    }
}

val fbWarmStartIsEmptyMethod = findMethodDirect {
    val warmStart = findMethod {
        matcher {
            returnType = "int"
            strings("maybeRefreshForWarmStart", "doHeadLoadOnEmptyFeed")
        }
    }.single { m ->
        !Modifier.isAbstract(m.modifiers) &&
            m.paramTypeNames.lastOrNull() == "java.lang.String"
    }
    warmStart.invokes.first { ref ->
        ref.declaredClassName == warmStart.declaredClassName &&
            ref.returnTypeName == "boolean" &&
            ref.paramTypeNames.isEmpty() &&
            Modifier.isPrivate(ref.modifiers)
    }
}

val fbUserLeftAppMethod = findMethodDirect {
    findMethod {
        matcher {
            returnType = "void"
            paramTypes("boolean")
            strings("onUserLeftApp", "BaseFeedCSRDataLoaderAdapter")
        }
    }.single()
}

val fbLoaderResetScheduleMethod = findMethodDirect {
    val leftApp = findMethod {
        matcher {
            returnType = "void"
            paramTypes("boolean")
            strings("onUserLeftApp", "BaseFeedCSRDataLoaderAdapter")
        }
    }.single()

    leftApp.invokes.single {
        it.returnTypeName == "void" &&
            it.paramTypeNames == listOf(
                "java.lang.Runnable",
                "java.lang.String",
                "java.lang.String",
                "long"
            )
    }
}

val BlockFeedAutoRefresh = patch(
    name = "Block feed auto refresh",
    description = "Keeps your place in the news feed when you come back to Facebook. Pull down to refresh.",
) {
    // 1. Prevent background loader reset scheduling on onUserLeftApp
    runCatching {
        val scheduleMethod = ::fbLoaderResetScheduleMethod.method
        ::fbUserLeftAppMethod.hookMethod(
            scopedHook(scheduleMethod) {
                before { param ->
                    if (!FacebookSettings.isEnabled(FacebookSettings.KEY_BLOCK_FEED_AUTO_REFRESH, true)) return@before
                    Logger.printDebug { "BlockFeedAutoRefresh: Skipped background loader reset schedule" }
                    param.result = null
                }
            }
        )
    }

    // 2. Skip warm-start refresh when the feed already has posts
    runCatching {
        val isEmptyMethod = ::fbWarmStartIsEmptyMethod.method.apply { isAccessible = true }
        ::fbWarmStartRefreshMethod.hookMethod(object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                if (!FacebookSettings.isEnabled(FacebookSettings.KEY_BLOCK_FEED_AUTO_REFRESH, true)) return
                val isEmpty = runCatching { isEmptyMethod.invoke(param.thisObject) as? Boolean }.getOrNull() ?: true
                if (!isEmpty) {
                    Logger.printDebug { "BlockFeedAutoRefresh: Skipped warm-start feed refresh" }
                    param.result = SKIPPED_WARM_START
                }
            }
        })
    }

    // 3. Block automatic refreshForRevisit on onResume / onAppForeground
    runCatching {
        val revisitMethod = ::fbRefreshForRevisitMethod.method
        val returnsVoid = revisitMethod.returnType == Void.TYPE
        ::fbRefreshForRevisitMethod.hookMethod(object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                if (!FacebookSettings.isEnabled(FacebookSettings.KEY_BLOCK_FEED_AUTO_REFRESH, true)) return
                val reason = param.args.getOrNull(4) as? String
                if (reason in AUTOMATIC_REASONS) {
                    Logger.printDebug { "BlockFeedAutoRefresh: Skipped revisit refresh ($reason)" }
                    param.result = if (returnsVoid) null else false
                }
            }
        })
    }
}
