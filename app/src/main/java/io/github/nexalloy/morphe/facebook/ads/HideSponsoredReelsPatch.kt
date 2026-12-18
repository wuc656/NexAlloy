package io.github.nexalloy.morphe.facebook.ads

import app.morphe.extension.shared.Logger
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import io.github.nexalloy.FingerprintNotApplicableException
import io.github.nexalloy.morphe.Fingerprint
import io.github.nexalloy.morphe.Opcode
import io.github.nexalloy.morphe.facebook.settings.FacebookSettings
import io.github.nexalloy.morphe.findClassDirect
import io.github.nexalloy.morphe.findMethodDirect
import io.github.nexalloy.morphe.findMethodListDirect
import io.github.nexalloy.morphe.opcodeEnum
import io.github.nexalloy.morphe.string
import io.github.nexalloy.morphe.strings
import io.github.nexalloy.patch
import io.github.nexalloy.scopedHook
import java.io.IOException
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.concurrent.Future

private const val GRAPHQL_STORY = "com.facebook.graphql.model.GraphQLStory"
private const val LISTENABLE_FUTURE = "com.google.common.util.concurrent.ListenableFuture"
private const val SETTABLE_FUTURE = "com.google.common.util.concurrent.SettableFuture"
private const val BANNER_FETCH_LOG = "Kicking off banner ads fetch"
private const val VIDEO_FETCH_LOG = "Kicking off video ad fetch"
private const val REELS_VIDEO_AD_QUERY = "FBFetchReelsVideoAdsQuery"
private const val EXTENDED_BREAK_QUERY = "FetchReelsExtendedAdBreakQuery"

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

private val PRIMITIVE_OR_VOID_TYPES = setOf(
    "void", "boolean", "int", "long", "float", "double", "char", "byte", "short"
)

private fun org.luckypray.dexkit.result.MethodData.isPoolVendSignature(): Boolean {
    if (Modifier.isStatic(modifiers) || returnTypeName in PRIMITIVE_OR_VOID_TYPES) return false
    return paramTypeNames == listOf(paramTypeNames.getOrNull(0), paramTypeNames.getOrNull(1), "java.util.List", "int") ||
        (paramTypeNames.size == 8 &&
            paramTypeNames[0] == "com.facebook.auth.usersession.FbUserSession" &&
            paramTypeNames[4] == "java.util.List" &&
            paramTypeNames[5] == "java.util.List" &&
            paramTypeNames[6] == "int" &&
            paramTypeNames[7] == "boolean")
}

val fbShortsPoolClass = findClassDirect {
    findClass {
        matcher {
            addMethod {
                strings("FBShortsSponsoredPool.")
            }
        }
    }.single()
}

val fbShortsAdPoolVendMethods = findMethodListDirect {
    val pool = fbShortsPoolClass()
    pool.methods.filter { m -> m.isPoolVendSignature() }
}

val fbShortsInheritedPoolVendMethods = findMethodListDirect {
    val pool = fbShortsPoolClass()
    val directSigs = pool.methods
        .filter { m -> m.isPoolVendSignature() }
        .map { m -> "${m.name}(${m.paramTypeNames.joinToString(",")})${m.returnTypeName}" }
        .toSet()

    val base = pool.superClass ?: throw FingerprintNotApplicableException("FbShorts pool has no superclass")
    val inherited = base.methods.filter { m ->
        !Modifier.isAbstract(m.modifiers) &&
            m.isPoolVendSignature() &&
            "${m.name}(${m.paramTypeNames.joinToString(",")})${m.returnTypeName}" !in directSigs
    }
    inherited.ifEmpty {
        throw FingerprintNotApplicableException("All FbShorts pool vend signatures are overridden directly")
    }
}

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

private fun List<org.luckypray.dexkit.result.InstructionData>.isFutureCallAt(index: Int): Boolean {
    val ref = this[index].methodRef ?: return false
    if (ref.returnTypeName == LISTENABLE_FUTURE || ref.returnTypeName == SETTABLE_FUTURE) return true
    val move = getOrNull(index + 1) ?: return false
    val put = getOrNull(index + 2) ?: return false
    return move.opcodeEnum == Opcode.MOVE_RESULT_OBJECT &&
        put.opcodeEnum == Opcode.IPUT_OBJECT &&
        put.fieldRef?.typeName == LISTENABLE_FUTURE
}

private fun List<org.luckypray.dexkit.result.InstructionData>.futureCallIndexBefore(log: String): Int {
    val logIndex = indexOfFirst { it.string == log }
    check(logIndex >= 0) { "\"$log\" not found in ad-break fetch" }
    return (logIndex - 1 downTo 0).first { isFutureCallAt(it) }
}

val reelsAdBreakFetchMethod = findMethodDirect {
    findMethod {
        matcher {
            returnType = "void"
            strings(BANNER_FETCH_LOG, VIDEO_FETCH_LOG)
        }
    }.single()
}

/**
 * <=589 dedicated banner ad-break fetch helper returning ListenableFuture/SettableFuture.
 */
val reelsAdBreakBannerFetchMethod = findMethodDirect {
    val fetch = reelsAdBreakFetchMethod()
    val code = fetch.instructions.toList()
    val ref = code[code.futureCallIndexBefore(BANNER_FETCH_LOG)].methodRef!!
    if (ref.returnTypeName != LISTENABLE_FUTURE && ref.returnTypeName != SETTABLE_FUTURE) {
        throw FingerprintNotApplicableException("Banner fetch helper does not directly return a Future (590+ uses inline executor)")
    }
    ref
}

/**
 * 590+ static executor submit call in adBreakFetch submitting the banner query task.
 */
val reelsAdBreakBannerTaskSubmitMethod = findMethodDirect {
    val fetch = reelsAdBreakFetchMethod()
    val code = fetch.instructions.toList()
    val submitIdx = code.futureCallIndexBefore(BANNER_FETCH_LOG)
    val ref = code[submitIdx].methodRef!!
    if (ref.returnTypeName == LISTENABLE_FUTURE || ref.returnTypeName == SETTABLE_FUTURE) {
        throw FingerprintNotApplicableException("Banner fetch uses dedicated <=589 helper")
    }
    ref
}

/**
 * 590+ fallback methods on the banner task class returning ListenableFuture inside adBreakFetch.
 */
val reelsAdBreakBannerTaskFutureMethods = findMethodListDirect {
    val fetch = reelsAdBreakFetchMethod()
    val code = fetch.instructions.toList()
    val submitIdx = code.futureCallIndexBefore(BANNER_FETCH_LOG)
    val submitRef = code[submitIdx].methodRef!!
    if (submitRef.returnTypeName == LISTENABLE_FUTURE || submitRef.returnTypeName == SETTABLE_FUTURE) {
        throw FingerprintNotApplicableException("Banner fetch uses dedicated <=589 helper")
    }
    val taskClassName = (submitIdx - 1 downTo 0).firstNotNullOfOrNull { idx ->
        code[idx].takeIf { it.opcodeEnum == Opcode.NEW_INSTANCE }?.classRef?.name
            ?.takeUnless { it.startsWith("java.") || it.startsWith("android.") }
    } ?: return@findMethodListDirect emptyList()
    code.mapNotNull { inst ->
        val ref = inst.methodRef ?: return@mapNotNull null
        if (ref.declaredClassName == taskClassName &&
            ref.paramTypeNames.isEmpty() &&
            ref.returnTypeName == LISTENABLE_FUTURE
        ) ref else null
    }.distinctBy { it.descriptor }
}

val reelsAdBreakVideoFetchMethods = findMethodListDirect {
    val fetch = reelsAdBreakFetchMethod()
    val code = fetch.instructions.toList()
    val videoFetcherRef = code[code.futureCallIndexBefore(VIDEO_FETCH_LOG)].methodRef!!
    findMethod {
        matcher {
            declaredClass(videoFetcherRef.declaredClassName)
        }
    }.filter { m ->
        m.returnTypeName == LISTENABLE_FUTURE || m.returnTypeName == SETTABLE_FUTURE
    }
}

/**
 * Paired [queryMethod, executorSubmitMethod] entries for FBFetchReelsVideoAdsQuery and FetchReelsExtendedAdBreakQuery (589/590+).
 */
val reelsQueryExecutorPairs = findMethodListDirect {
    val pairs = mutableListOf<org.luckypray.dexkit.result.MethodData>()
    for (queryLiteral in listOf(REELS_VIDEO_AD_QUERY, EXTENDED_BREAK_QUERY)) {
        val holders = findMethod {
            matcher {
                strings(queryLiteral)
            }
        }
        for (m in holders) {
            val code = m.instructions.toList()
            val qIdx = code.indexOfFirst { it.string == queryLiteral }
            if (qIdx < 0) continue
            val execRef = (qIdx until code.size).firstNotNullOfOrNull { i ->
                val inst = code[i]
                if (inst.opcodeEnum != Opcode.INVOKE_STATIC && inst.opcodeEnum != Opcode.INVOKE_STATIC_RANGE) {
                    return@firstNotNullOfOrNull null
                }
                val ref = inst.methodRef ?: return@firstNotNullOfOrNull null
                if (Modifier.isStatic(ref.modifiers) &&
                    (ref.returnTypeName == SETTABLE_FUTURE || ref.returnTypeName == LISTENABLE_FUTURE)
                ) ref else null
            } ?: continue
            pairs += m
            pairs += execRef
        }
    }
    pairs
}

val reelsDeferredCardStateClass = findClassDirect {
    val nameMethod = findMethod {
        matcher {
            returnType = "java.lang.String"
            paramCount = 0
            strings("UnresolvedWithDeferredCardState")
        }
    }.single()
    val code = nameMethod.instructions.toList()
    val litIdx = code.indexOfFirst { it.string == "UnresolvedWithDeferredCardState" }
    val testedType = (maxOf(0, litIdx - 4) until litIdx).reversed().firstNotNullOfOrNull { idx ->
        code[idx].takeIf { it.opcodeEnum == Opcode.INSTANCE_OF }?.classRef?.name
    }
    if (testedType != null) {
        findClass { matcher { className(testedType) } }.single()
    } else {
        nameMethod.declaredClass!!
    }
}

val reelsUnresolvedAdTickMethod = findMethodDirect {
    var current: org.luckypray.dexkit.result.ClassData? = reelsDeferredCardStateClass()
    var found: org.luckypray.dexkit.result.MethodData? = null
    while (current != null) {
        val tick = current.methods.firstOrNull { m ->
            !Modifier.isAbstract(m.modifiers) &&
                !Modifier.isStatic(m.modifiers) &&
                m.returnTypeName == "long" &&
                m.paramTypeNames.size == 2 &&
                m.paramTypeNames[1] == "int"
        }
        if (tick != null) {
            found = tick
            break
        }
        current = current.superClass
    }
    found ?: error("Ad-break tick method not found in ${reelsDeferredCardStateClass().name} hierarchy")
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
        ReelsAdPoolVend2Fingerprint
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
    runCatching {
        ::fbShortsAdPoolVendMethods.dexMethodList.forEach { method ->
            runCatching {
                method.hookMethod {
                    before { param ->
                        if (!FacebookSettings.isEnabled(FacebookSettings.KEY_HIDE_SPONSORED_REELS, true)) return@before
                        Logger.printDebug { "Hide sponsored reels: Held FbShorts ad pool vend to null" }
                        param.result = null
                    }
                }
            }
        }
        val fbShortsPool = ::fbShortsPoolClass.clazz
        ::fbShortsInheritedPoolVendMethods.dexMethodList.forEach { method ->
            runCatching {
                method.hookMethod {
                    before { param ->
                        if (!FacebookSettings.isEnabled(FacebookSettings.KEY_HIDE_SPONSORED_REELS, true)) return@before
                        if (fbShortsPool.isInstance(param.thisObject)) {
                            Logger.printDebug { "Hide sponsored reels: Held FbShorts inherited pool vend to null" }
                            param.result = null
                        }
                    }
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
    // 590+: scoped intercept on adBreakFetch banner task executor submit & task future getter
    runCatching {
        val submitMethod = ::reelsAdBreakBannerTaskSubmitMethod.method
        ::reelsAdBreakFetchMethod.hookMethod(
            scopedHook(submitMethod) {
                before { param ->
                    if (!FacebookSettings.isEnabled(FacebookSettings.KEY_HIDE_SPONSORED_REELS, true)) return@before
                    val expectedReturnType = submitMethod.returnType
                    val failed = createFailedFuture(classLoader)
                    if (failed != null && expectedReturnType.isAssignableFrom(failed.javaClass)) {
                        Logger.printDebug { "Hide sponsored reels: Blocked 590 banner task submit (SettableFuture)" }
                        param.result = failed
                        return@before
                    }
                    // If return type is a concrete wrapper (e.g., TrustedListenableFutureTask), cancel the task arg and return it directly
                    val taskArg = param.args?.firstOrNull { it != null && expectedReturnType.isInstance(it) }
                    if (taskArg is Future<*>) {
                        runCatching { taskArg.cancel(false) }
                        Logger.printDebug { "Hide sponsored reels: Cancelled 590 banner task before executor submit" }
                        param.result = taskArg
                    }
                }
            }
        )
    }
    runCatching {
        ::reelsAdBreakBannerTaskFutureMethods.dexMethodList.forEach { taskFutureMethod ->
            runCatching {
                ::reelsAdBreakFetchMethod.hookMethod(
                    scopedHook(taskFutureMethod.toMethod()) {
                        before { param ->
                            if (!FacebookSettings.isEnabled(FacebookSettings.KEY_HIDE_SPONSORED_REELS, true)) return@before
                            val failed = createFailedFuture(classLoader) ?: return@before
                            Logger.printDebug { "Hide sponsored reels: Blocked 590 banner task future getter" }
                            param.result = failed
                        }
                    }
                )
            }
        }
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
    // 589/590+: scoped intercept on GraphQL static executor calls inside FBFetchReelsVideoAdsQuery & FetchReelsExtendedAdBreakQuery
    runCatching {
        ::reelsQueryExecutorPairs.dexMethodList.chunked(2).forEach { pair ->
            if (pair.size < 2) return@forEach
            val queryMethod = pair[0]
            val execMethod = pair[1]
            runCatching {
                queryMethod.hookMethod(
                    scopedHook(execMethod.toMethod()) {
                        before { param ->
                            if (!FacebookSettings.isEnabled(FacebookSettings.KEY_HIDE_SPONSORED_REELS, true)) return@before
                            val failed = createFailedFuture(classLoader) ?: return@before
                            Logger.printDebug { "Hide sponsored reels: Blocked GraphQL Reels ad query executor submit" }
                            param.result = failed
                        }
                    }
                )
            }
        }
    }
    runCatching {
        val deferredStateClass = ::reelsDeferredCardStateClass.clazz
        ::reelsUnresolvedAdTickMethod.hookMethod(object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                if (!FacebookSettings.isEnabled(FacebookSettings.KEY_HIDE_SPONSORED_REELS, true)) return
                if (!deferredStateClass.isInstance(param.thisObject)) return
                Logger.printDebug { "Hide sponsored reels: Stopped unresolved ad poller" }
                param.result = -1L
            }
        })
    }
}
