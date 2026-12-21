/*
 * Copyright 2026 HushThreads contributors
 * https://github.com/SysAdminDoc/HushThreads
 */
package io.github.nexalloy.morphe.threads.ads

import app.morphe.extension.shared.Logger
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XC_MethodReplacement
import io.github.nexalloy.patch
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.Optional
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicReference

private val AD_UNIT_TYPES = setOf(
    "AD",
    "AD4AD",
    "INTENT_AWARE_AD_PIVOT",
    "STAND_ALONE_MULTI_AD_PIVOT",
    "ADS_FEEDBACK_INTERFACE",
    "ADS_FEEDBACK_INTERFACE_INTERESTS_PICKER",
    "ADS_FEEDBACK_INTERFACE_REPETITION"
)

val HideThreadsAds = patch(
    name = "HushThreads Hide ads",
    description = "Removes sponsored and ad posts from Threads feed (including For You cache writes, single-ad inserts, and permalink replies) before they are cached or rendered (HushThreads).",
    use = true
) {
    // 1. Guard client-side ad injector
    runCatching {
        ::adInjectorFingerprint.hookMethod(XC_MethodReplacement.returnConstant(false))
    }

    val dexkitMediaClass: Class<*>? = runCatching { ::postModelClass.clazz }.getOrNull()
    val mediaClass: Class<*>? by lazy(LazyThreadSafetyMode.PUBLICATION) {
        dexkitMediaClass ?: runCatching { classLoader.loadClass(MEDIA_CLASS) }.getOrNull()
    }
    // Resolve Media.isAd via DexKit during patch initialization (while dexkit bridge is open)
    val dexkitIsAdMethod: Method? = runCatching {
        ::mediaIsAdMethod.method.apply {
            isAccessible = true
            Logger.printInfo { "HushThreads: Resolved Media.isAd via DexKit: $name" }
        }
    }.getOrNull()
    val resolvedIsAdMethod: Method? by lazy(LazyThreadSafetyMode.PUBLICATION) {
        dexkitIsAdMethod ?: mediaClass?.declaredMethods?.firstOrNull { m ->
            m.returnType == java.lang.Boolean.TYPE &&
                m.parameterTypes.isEmpty() &&
                !Modifier.isStatic(m.modifiers) &&
                m.name == "DKT"
        }?.apply {
            isAccessible = true
            Logger.printInfo { "HushThreads: Found Media isAd method by DKT symbol: $name" }
        }
    }

    val unitTypeFieldCache = ConcurrentHashMap<Class<*>, Optional<Field>>()
    val mediaGetterCache = ConcurrentHashMap<Class<*>, Optional<Method>>()

    fun isAdUnitType(item: Any?): Boolean {
        if (item == null) return false
        val field = unitTypeFieldCache.computeIfAbsent(item.javaClass) { clazz ->
            val found = clazz.declaredFields.firstOrNull { f ->
                !Modifier.isStatic(f.modifiers) && f.type.isEnum &&
                    runCatching {
                        val names = (f.type.enumConstants as? Array<*>)?.mapNotNull { (it as? Enum<*>)?.name }?.toSet().orEmpty()
                        "AD" in names && "THREAD" in names
                    }.getOrDefault(false)
            }?.apply { isAccessible = true }
            Optional.ofNullable(found)
        }.orElse(null) ?: return false
        val unitType = runCatching { field.get(item) as? Enum<*> }.getOrNull() ?: return false
        return unitType.name in AD_UNIT_TYPES
    }

    fun getMediaFromItem(item: Any?): Any? {
        val mc = mediaClass ?: return null
        if (item == null) return null
        val getter = mediaGetterCache.computeIfAbsent(item.javaClass) { clazz ->
            val found = clazz.declaredMethods.firstOrNull { m ->
                m.returnType == mc && m.parameterTypes.isEmpty() && !Modifier.isStatic(m.modifiers)
            }?.apply { isAccessible = true }
            Optional.ofNullable(found)
        }.orElse(null) ?: return null
        return runCatching { getter.invoke(item) }.getOrNull()
    }

    fun isAd(media: Any?): Boolean {
        val m = resolvedIsAdMethod ?: return false
        if (media == null) return false
        return runCatching { m.invoke(media) as? Boolean ?: false }.getOrDefault(false)
    }

    fun isAdItem(item: Any?): Boolean {
        if (item == null) return false
        if (isAdUnitType(item)) return true
        val media = getMediaFromItem(item)
        return media != null && isAd(media)
    }

    val filterListHook = object : XC_MethodHook() {
        @Suppress("UNCHECKED_CAST")
        override fun beforeHookedMethod(param: MethodHookParam) {
            val listIndex = param.args.indexOfFirst { it is List<*> }
            if (listIndex == -1) return
            val list = param.args[listIndex] as? List<Any?> ?: return
            if (list.isEmpty()) return

            if (list.none { isAdItem(it) }) return

            val beforeSize = list.size
            val filtered = list.filterNot { isAdItem(it) }
            param.args[listIndex] = filtered
            Logger.printDebug { "HushThreads: Filtered ${beforeSize - filtered.size} ad posts from feed cache list" }
        }
    }

    // 2. Filter fetched page merge
    runCatching {
        ::feedPageMergeMethod.hookMethod(filterListHook)
    }.onFailure {
        Logger.printDebug { "HushThreads: Failed to hook feedPageMergeMethod: ${it.message}" }
    }

    // 3. Filter additional For You suspend list writes (refresh, paging, append, rebuild)
    runCatching {
        ::forYouListWriteMethods.dexMethodList.forEach { method ->
            method.hookMethod(filterListHook)
        }
    }.onFailure {
        Logger.printDebug { "HushThreads: Failed to hook forYouListWriteMethods: ${it.message}" }
    }

    // 4. Block single-item writes in BarcelonaFeedCache when the item is an ad
    runCatching {
        val doneUnit = runCatching { ::forYouDoneUnitField.field.apply { isAccessible = true }.get(null) }.getOrNull()
        if (doneUnit != null) {
            val itemWrites = ::forYouItemWriteMethods.dexMethodList
            itemWrites.forEach { method ->
                method.hookMethod(object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        val item = param.args.firstOrNull() ?: return
                        if (isAdItem(item)) {
                            param.result = doneUnit
                            Logger.printDebug { "HushThreads: Blocked single ad item write to feed cache" }
                        }
                    }
                })
            }
        }
    }.onFailure {
        Logger.printDebug { "HushThreads: Failed to hook forYouItemWriteMethods: ${it.message}" }
    }

    // 5. Block For You standalone single-ad insert into an existing cached page
    runCatching {
        val noPageCode = runCatching { ::forYouAdInsertNoPageField.field.apply { isAccessible = true }.get(null) }.getOrNull()
        if (noPageCode != null) {
            val cachedInsertItemField = AtomicReference<Field?>(null)
            ::forYouAdInsertMethod.hookMethod(object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    var hit = param.args.any { arg -> arg != null && isAdItem(arg) }
                    if (!hit) {
                        val holder = param.args.firstOrNull { it != null && !it.javaClass.isPrimitive && it !is Number && it !is String }
                        if (holder != null) {
                            val field = cachedInsertItemField.get() ?: holder.javaClass.declaredFields.firstOrNull { f ->
                                if (Modifier.isStatic(f.modifiers) || f.type.isPrimitive || f.type == String::class.java) return@firstOrNull false
                                f.isAccessible = true
                                val candidate = runCatching { f.get(holder) }.getOrNull() ?: return@firstOrNull false
                                isAdItem(candidate) || getMediaFromItem(candidate) != null
                            }?.apply { isAccessible = true }?.also { cachedInsertItemField.compareAndSet(null, it) }
                            val item = runCatching { field?.get(holder) }.getOrNull()
                            if (item != null && isAdItem(item)) {
                                hit = true
                            }
                        }
                    }
                    if (hit) {
                        param.result = noPageCode
                        Logger.printDebug { "HushThreads: Blocked standalone For You ad insert" }
                    }
                }
            })
        }
    }.onFailure {
        Logger.printDebug { "HushThreads: Failed to hook forYouAdInsertMethod: ${it.message}" }
    }

    // 6. Clear permalink ads from opened post replies
    runCatching {
        ::permalinkAdResultConstructor.hookMethod(object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                param.args[0] = java.util.Collections.emptyList<Any?>()
                param.args[1] = 0
                Logger.printDebug { "HushThreads: Cleared permalink ads from opened post replies" }
            }
        })
    }.onFailure {
        Logger.printDebug { "HushThreads: Failed to hook permalinkAdResultConstructor: ${it.message}" }
    }
}
