package io.github.nexalloy.morphe.facebook.ads

import app.morphe.extension.shared.Logger
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import io.github.nexalloy.morphe.Fingerprint
import io.github.nexalloy.morphe.facebook.settings.FacebookSettings
import io.github.nexalloy.morphe.findClassDirect
import io.github.nexalloy.morphe.findMethodDirect
import io.github.nexalloy.morphe.findMethodListDirect
import io.github.nexalloy.morphe.strings
import io.github.nexalloy.patch
import java.io.IOException
import java.lang.reflect.Field
import java.lang.reflect.Method

private const val GRAPHQL_STORY = "com.facebook.graphql.model.GraphQLStory"
private const val LISTENABLE_FUTURE = "com.google.common.util.concurrent.ListenableFuture"
private const val SETTABLE_FUTURE = "com.google.common.util.concurrent.SettableFuture"
private const val BANNER_FETCH_LOG = "Kicking off banner ads fetch"
private const val VIDEO_FETCH_LOG = "Kicking off video ad fetch"

internal object ReelsMaybeInsertAdsFingerprint : Fingerprint(returnType = "V", strings = listOf("VideoHomeDataControllerImpl.maybeInsertAds"))
internal object ReelsRealtimeIntentFingerprint : Fingerprint(returnType = "V", strings = listOf("VideoHomeDataControllerAdsUtil.maybeInsertFbShortsRealtimeIntentItem"))
internal object ReelsSfdAdsFingerprint : Fingerprint(returnType = "V", strings = listOf("VideoHomeDataControllerSfdAdsUtil"))
internal object PreEofIfuInjectorFingerprint : Fingerprint(returnType = "V", strings = listOf("PreEofIfuSectionAdapter"))

internal object ReelsAdPoolVend1Fingerprint : Fingerprint(
    custom = {
        usingStrings("-WVCDF-NO-AD")
        paramTypes("com.facebook.auth.usersession.FbUserSession", null, null, null, "java.util.List", "java.util.List", "int", "boolean")
    }
)

internal object ReelsAdPoolVend2Fingerprint : Fingerprint(
    custom = {
        usingStrings("-WVCDF-NO-AD")
        paramTypes(null, null, "java.util.List", "int")
    }
)

internal object FbShortsAdPoolVendFingerprint : Fingerprint(
    custom = {
        declaredClass {
            usingStrings("FBShortsSponsoredPool.")
        }
        paramTypes(null, null, "java.util.List", "int")
    }
)

internal object FbShortsAdPoolVendValidateFingerprint : Fingerprint(
    custom = {
        declaredClass {
            usingStrings("FBShortsSponsoredPool.")
        }
        paramTypes("com.facebook.auth.usersession.FbUserSession", null, null, null, "java.util.List", "java.util.List", "int", "boolean")
    }
)

/**
 * Matches ProfileReelsAsyncAdsQuery senders (void methods in <=587, or callers of static builder in 588+).
 */
val profileReelAdSenders = findMethodListDirect {
    val holding = findMethod {
        matcher {
            strings("ProfileReelsAsyncAdsQuery")
        }
    }
    val voidDirect = holding.filter { it.returnTypeName == "void" }
    if (voidDirect.isNotEmpty()) return@findMethodListDirect voidDirect

    val builder = holding.first { it.returnTypeName != "void" }
    findMethod {
        matcher {
            returnType = "void"
            addInvoke {
                declaredClass(builder.declaredClassName)
                name = builder.name
            }
        }
    }
}

/**
 * Resolves server-embedded Reels ad base class and item collection class from SfdAdInsert constructor.
 */
val reelsAdBaseClass = findClassDirect {
    val sfd = findMethod {
        matcher {
            returnType = "void"
            strings("VideoHomeDataControllerSfdAdsUtil")
        }
    }.first()
    val ctorParams = findClass {
        matcher { className(sfd.declaredClassName) }
    }.single().methods.first { it.name == "<init>" }.paramTypeNames

    ctorParams.firstNotNullOf { paramType ->
        findClass { matcher { className(paramType) } }.singleOrNull()?.takeIf { c ->
            c.methods.any { m -> m.returnTypeName == GRAPHQL_STORY && m.paramTypeNames.isEmpty() }
        }
    }
}

val reelsAdCollectionClass = findClassDirect {
    val sfd = findMethod {
        matcher {
            returnType = "void"
            strings("VideoHomeDataControllerSfdAdsUtil")
        }
    }.first()
    val ctorParams = findClass {
        matcher { className(sfd.declaredClassName) }
    }.single().methods.first { it.name == "<init>" }.paramTypeNames

    ctorParams.firstNotNullOf { paramType ->
        findClass { matcher { className(paramType) } }.singleOrNull()?.takeIf { c ->
            c.methods.any { m ->
                m.returnTypeName == "boolean" && m.paramTypeNames == listOf("java.util.Collection")
            }
        }
    }
}

val reelsSectionControllerClass = findClassDirect {
    findMethod {
        matcher {
            returnType = "void"
            strings("VideoHomeDataControllerImpl.maybeInsertAds")
        }
    }.first().let { m ->
        findClass { matcher { className(m.declaredClassName) } }.single()
    }
}

val reelsAdBreakBannerFetchMethod = findMethodDirect {
    val fetch = findMethod {
        matcher {
            returnType = "void"
            strings(BANNER_FETCH_LOG, VIDEO_FETCH_LOG)
        }
    }.single()
    val code = fetch.instructions.toList()
    val logIndex = code.indexOfFirst { it.string == BANNER_FETCH_LOG }
    code.take(logIndex).mapNotNull { it.methodRef }.last { it.returnTypeName == LISTENABLE_FUTURE }
}

val reelsAdBreakVideoFetchMethods = findMethodListDirect {
    val fetch = findMethod {
        matcher {
            returnType = "void"
            strings(BANNER_FETCH_LOG, VIDEO_FETCH_LOG)
        }
    }.single()
    val code = fetch.instructions.toList()
    val logIndex = code.indexOfFirst { it.string == VIDEO_FETCH_LOG }
    val videoFetcherRef = code.take(logIndex).mapNotNull { it.methodRef }.last { it.returnTypeName == LISTENABLE_FUTURE }
    findMethod {
        matcher {
            declaredClass(videoFetcherRef.declaredClassName)
            returnType = LISTENABLE_FUTURE
        }
    }.toList()
}

val reelsUnresolvedAdTickMethod = findMethodDirect {
    val stateClass = findMethod {
        matcher {
            returnType = "java.lang.String"
            paramCount = 0
            strings("UnresolvedWithDeferredCardState")
        }
    }.single().declaredClassName
    findMethod {
        matcher {
            declaredClass(stateClass)
            returnType = "long"
            paramCount = 2
        }
    }.single { it.paramTypeNames[1] == "int" }
}

private fun filterCollectionAds(items: Collection<*>?, adBaseClass: Class<*>): MutableList<Any?>? {
    if (items == null || items.isEmpty()) return null
    var hasAd = false
    for (item in items) {
        if (item != null && adBaseClass.isInstance(item)) {
            hasAd = true
            break
        }
    }
    if (!hasAd) return null
    return items.filterNotTo(ArrayList(items.size)) { it != null && adBaseClass.isInstance(it) }
}

private fun filterSectionListAds(page: List<*>?, adBaseClass: Class<*>): MutableList<Any?>? {
    if (page == null || page.isEmpty()) return null
    var anyDropped = false
    var sectionEmptied = false
    val kept = ArrayList<Any?>(page.size)

    for (section in page) {
        if (section == null) {
            kept.add(null)
            continue
        }
        var removedHere = 0
        var hasRemaining = false
        for (field in section.javaClass.declaredFields) {
            if (!List::class.java.isAssignableFrom(field.type)) continue
            field.isAccessible = true
            val items = runCatching { field.get(section) as? MutableList<*> ?: field.get(section) as? List<*> }.getOrNull()
                ?: continue
            val ads = items.filter { it != null && adBaseClass.isInstance(it) }
            if (ads.isNotEmpty()) {
                removedHere += ads.size
                anyDropped = true
                val mut = runCatching {
                    @Suppress("UNCHECKED_CAST")
                    (items as MutableList<Any?>).removeAll(ads.toSet())
                    items
                }.getOrElse {
                    val replacement = items.filterNotTo(ArrayList()) { it != null && adBaseClass.isInstance(it) }
                    runCatching { field.set(section, replacement) }
                    replacement
                }
                if (mut.isNotEmpty()) hasRemaining = true
            } else if (items.isNotEmpty()) {
                hasRemaining = true
            }
        }
        if (removedHere > 0 && !hasRemaining) {
            sectionEmptied = true
        } else {
            kept.add(section)
        }
    }
    if (!anyDropped) return null
    return if (sectionEmptied) kept else null
}

private fun createFailedFuture(classLoader: ClassLoader): Any? = runCatching {
    val settableClass = classLoader.loadClass(SETTABLE_FUTURE)
    val future = settableClass.getMethod("create").invoke(null)
    val setException = settableClass.getMethod("setException", Throwable::class.java)
    setException.invoke(future, IOException("Reels ad fetch blocked"))
    future
}.getOrNull()

val HideSponsoredReels = patch(
    name = "Hide sponsored reels",
    description = "Removes ads from Reels and Watch (including profile/Page Reels tabs), product banners over a reel, and ads inside a video.",
) {
    val fingerprints = listOf(
        ReelsMaybeInsertAdsFingerprint,
        ReelsRealtimeIntentFingerprint,
        ReelsSfdAdsFingerprint,
        PreEofIfuInjectorFingerprint
    )

    fingerprints.forEach { fp ->
        runCatching {
            fp.hookMethod {
                before { param ->
                    if (!FacebookSettings.isEnabled(FacebookSettings.KEY_HIDE_SPONSORED_REELS, true)) return@before
                    Logger.printDebug { "Hide sponsored reels: Blocked ad insertion" }
                    param.result = null // Returns void immediately
                }
            }
        }
    }

    // VideoHomeSponsoredPool (-WVCDF-NO-AD) and FbShortsSponsoredPool (FBShortsSponsoredPool.)
    listOf(
        ReelsAdPoolVend1Fingerprint,
        ReelsAdPoolVend2Fingerprint,
        FbShortsAdPoolVendFingerprint,
        FbShortsAdPoolVendValidateFingerprint
    ).forEach { fp ->
        runCatching {
            fp.hookMethod {
                before { param ->
                    if (!FacebookSettings.isEnabled(FacebookSettings.KEY_HIDE_SPONSORED_REELS, true)) return@before
                    Logger.printDebug { "Hide sponsored reels: Held ad pool vend to null" }
                    param.result = null
                }
            }
        }
    }

    // Profile / Page Reels tab ad fetch (ProfileReelsAsyncAdsQuery)
    runCatching {
        ::profileReelAdSenders.dexMethodList.forEach { sender ->
            runCatching {
                sender.hookMethod {
                    before { param ->
                        if (!FacebookSettings.isEnabled(FacebookSettings.KEY_HIDE_SPONSORED_REELS, true)) return@before
                        Logger.printDebug { "Hide sponsored reels: Held ProfileReelsAsyncAdsQuery" }
                        param.result = null
                    }
                }
            }
        }
    }

    // Server-embedded Reels ads in collection pages & controller section wrappers
    runCatching {
        val adBaseClass = ::reelsAdBaseClass.clazz
        val collectionClass = ::reelsAdCollectionClass.clazz
        val controllerClass = ::reelsSectionControllerClass.clazz

        val insertPage = collectionClass.declaredMethods.firstOrNull { m ->
            m.returnType == Boolean::class.javaPrimitiveType &&
                m.parameterTypes.size == 2 &&
                m.parameterTypes[0] == Int::class.javaPrimitiveType &&
                m.parameterTypes[1] == Collection::class.java
        }
        val announcePage = collectionClass.declaredMethods.firstOrNull { m ->
            m.returnType == Void.TYPE &&
                m.parameterTypes.size == 2 &&
                m.parameterTypes[0] == collectionClass &&
                m.parameterTypes[1] == Collection::class.java
        }
        if (insertPage != null) {
            XposedBridge.hookMethod(insertPage, object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    if (!FacebookSettings.isEnabled(FacebookSettings.KEY_HIDE_SPONSORED_REELS, true)) return
                    val filtered = filterCollectionAds(param.args.getOrNull(1) as? Collection<*>, adBaseClass) ?: return
                    param.args[1] = filtered
                    Logger.printDebug { "Hide sponsored reels: Filtered embedded ads from insertPage" }
                }
            })
        }
        if (announcePage != null) {
            XposedBridge.hookMethod(announcePage, object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    if (!FacebookSettings.isEnabled(FacebookSettings.KEY_HIDE_SPONSORED_REELS, true)) return
                    val filtered = filterCollectionAds(param.args.getOrNull(1) as? Collection<*>, adBaseClass) ?: return
                    param.args[1] = filtered
                    Logger.printDebug { "Hide sponsored reels: Filtered embedded ads from announcePage" }
                }
            })
        }

        val addSectionPage = controllerClass.declaredMethods.firstOrNull { m ->
            m.returnType == Boolean::class.javaPrimitiveType &&
                m.parameterTypes.size == 1 &&
                m.parameterTypes[0] == List::class.java
        }
        if (addSectionPage != null) {
            XposedBridge.hookMethod(addSectionPage, object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    if (!FacebookSettings.isEnabled(FacebookSettings.KEY_HIDE_SPONSORED_REELS, true)) return
                    val filtered = filterSectionListAds(param.args.getOrNull(0) as? List<*>, adBaseClass) ?: return
                    param.args[0] = filtered
                    Logger.printDebug { "Hide sponsored reels: Filtered embedded ads from section wrapper" }
                }
            })
        }
    }

    // Reels ad-break banner & video ad fetch interception (return failed ListenableFuture)
    runCatching {
        ::reelsAdBreakBannerFetchMethod.hookMethod(object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                if (!FacebookSettings.isEnabled(FacebookSettings.KEY_HIDE_SPONSORED_REELS, true)) return
                val failed = createFailedFuture(classLoader) ?: return
                Logger.printDebug { "Hide sponsored reels: Blocked banner ad-break fetch" }
                param.result = failed
            }
        })
    }
    runCatching {
        ::reelsAdBreakVideoFetchMethods.dexMethodList.forEach { method ->
            runCatching {
                method.hookMethod {
                    before { param ->
                        if (!FacebookSettings.isEnabled(FacebookSettings.KEY_HIDE_SPONSORED_REELS, true)) return@before
                        val failed = createFailedFuture(classLoader) ?: return@before
                        Logger.printDebug { "Hide sponsored reels: Blocked video ad-break fetch" }
                        param.result = failed
                    }
                }
            }
        }
    }
    runCatching {
        ::reelsUnresolvedAdTickMethod.hookMethod(object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                if (!FacebookSettings.isEnabled(FacebookSettings.KEY_HIDE_SPONSORED_REELS, true)) return
                Logger.printDebug { "Hide sponsored reels: Stopped unresolved ad poller" }
                param.result = -1L
            }
        })
    }
}
