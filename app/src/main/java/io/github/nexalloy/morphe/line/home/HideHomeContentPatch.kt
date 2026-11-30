package io.github.nexalloy.morphe.line.home

import app.morphe.extension.shared.Logger
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import io.github.nexalloy.morphe.findMethodDirect
import io.github.nexalloy.morphe.line.shared.LineHomeModuleFilter
import io.github.nexalloy.morphe.line.shared.lineHomePageDataClass
import io.github.nexalloy.morphe.strings
import io.github.nexalloy.patch

private val HOME_AD_MODULE_TYPES = setOf(
    "HomeContentsRecommendation",
    "HomePerformanceAd",
    "FLEX",
    "AdModel"
)

val lineHomeLoadMoreContentMethod = findMethodDirect {
    val pageDataClass = findMethod {
        matcher {
            name = "toString"
            returnType = "java.lang.String"
            strings("PageData(modules=")
        }
    }.single().declaredClassName

    val repositoryType = pageDataClass.substringBefore('$')
    val gcsPageClass = findMethod {
        matcher {
            name = "toString"
            returnType = "java.lang.String"
            strings("GcsPageWithModules(pageId=")
        }
    }.single().declaredClassName

    findMethod {
        matcher {
            returnType = "void"
            paramTypes("boolean")
            addUsingField {
                type(repositoryType)
            }
            addUsingField {
                declaredClass(gcsPageClass)
            }
        }
    }.single()
}

val HideLineHomeModules = patch(
    name = "Hide LINE Home ad & promo modules",
    description = "Hides recommended stickers, hot topics, and ad modules on the LINE Home tab.",
    use = false
) {
    runCatching {
        val pageDataClass = ::lineHomePageDataClass.clazz
        LineHomeModuleFilter.registerFilter(classLoader, pageDataClass) { type ->
            type in HOME_AD_MODULE_TYPES
        }
    }
}

val HideLineHomeFeed = patch(
    name = "Hide LINE Home content feed",
    description = "Removes the content feed below the friends list on the LINE Home tab (LINE NEWS, OA posts, rankings).",
    use = false
) {
    runCatching {
        val pageDataClass = ::lineHomePageDataClass.clazz
        LineHomeModuleFilter.registerFilter(classLoader, pageDataClass) { type ->
            type.startsWith("HomeFeed")
        }

        // Clear parameter index 5 (6th arg = isLoadingMore) on PageData constructor
        pageDataClass.declaredConstructors.filter { ctor ->
            ctor.parameterTypes.firstOrNull() == List::class.java &&
                ctor.parameterTypes.getOrNull(5) == Boolean::class.javaPrimitiveType
        }.forEach { ctor ->
            XposedBridge.hookMethod(ctor, object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    if (param.args.size > 5 && param.args[5] is Boolean) {
                        param.args[5] = false
                    }
                }
            })
        }

        // Stop loadMoreContent paging loop
        ::lineHomeLoadMoreContentMethod.hookMethod(object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                Logger.printDebug { "LINE HideHomeFeed: Blocked loadMoreContent pager" }
                param.result = null
            }
        })
    }
}
