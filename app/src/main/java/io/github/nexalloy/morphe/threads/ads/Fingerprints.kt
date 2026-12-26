/*
 * Copyright 2026 HushThreads contributors
 * https://github.com/SysAdminDoc/HushThreads
 */
package io.github.nexalloy.morphe.threads.ads

import io.github.nexalloy.morphe.AccessFlags
import io.github.nexalloy.morphe.Fingerprint
import io.github.nexalloy.morphe.Opcode
import io.github.nexalloy.morphe.findClassDirect
import io.github.nexalloy.morphe.findFieldDirect
import io.github.nexalloy.morphe.findMethodDirect
import io.github.nexalloy.morphe.findMethodListDirect
import io.github.nexalloy.morphe.literal
import io.github.nexalloy.morphe.opcodeEnum
import io.github.nexalloy.morphe.strings
import org.luckypray.dexkit.result.MethodData
import java.lang.reflect.Modifier

internal const val FEED_CACHE = "Lcom/instagram/barcelona/feed/data/cache/BarcelonaFeedCache;"
internal const val FEED_CACHE_CLASS = "com.instagram.barcelona.feed.data.cache.BarcelonaFeedCache"
internal const val MEDIA = "Lcom/instagram/feed/media/Media;"
internal const val MEDIA_CLASS = "com.instagram.feed.media.Media"
private const val POST_TYPE_NAME = "XDTMediaDict"
private val TREE_MODEL_PREFIX = listOf(
    "com.facebook.pando.NodeViewScope",
    "com.facebook.pando.TreeJNI",
    "com.instagram.common.session.UserSession"
)
private val CACHE_READ_ONLY_PARAMS = setOf("long", "java.lang.String", "java.util.Set")
internal val INJECTED_FIELD = "injected".hashCode()
internal const val PERMALINK_AD_FETCHER = "Lcom/instagram/barcelona/sponsored/permalink/ThreadsPermalinkAdFetcher;"
internal const val PERMALINK_ADS_PATH = "text_feed/threads_permalink_ads/"
internal const val FOR_YOU_LOCAL_SOURCE_CLASS = "com.instagram.barcelona.feed.data.cache.ForYouFeedLocalDataSource"
internal const val FEED_CACHE_HANDLER_CLASS = "com.instagram.barcelona.feed.data.cache.BarcelonaFeedCacheHandler"
private const val NO_PAGE_ANSWER = "FEED_CACHE_EMPTY"

/**
 * Post model class (named com.instagram.feed.media.Media <=457, obfuscated by Redex in 458+).
 */
val postModelClass = findClassDirect {
    findClass {
        matcher { className(MEDIA_CLASS) }
    }.singleOrNull() ?: findClass {
        matcher { usingStrings(POST_TYPE_NAME) }
    }.single { cls ->
        val hasTypeName = cls.methods.any { m ->
            m.name == "getTypeName" &&
                m.paramTypeNames.isEmpty() &&
                m.returnTypeName == "java.lang.String" &&
                m.instructions.any { it.string == POST_TYPE_NAME }
        }
        val hasTreeCtor = cls.methods.any { m ->
            m.name == "<init>" &&
                m.paramTypeNames.size > TREE_MODEL_PREFIX.size &&
                m.paramTypeNames.take(TREE_MODEL_PREFIX.size) == TREE_MODEL_PREFIX
        }
        hasTypeName && hasTreeCtor
    }
}

private fun MethodData.findItemClassName(mediaClassName: String): String? = instructions.firstNotNullOfOrNull { inst ->
    inst.methodRef?.takeIf { ref ->
        ref.returnTypeName == mediaClassName &&
            ref.paramTypeNames.isEmpty() &&
            ref.declaredClassName != mediaClassName
    }?.declaredClassName
}

/**
 * BarcelonaFeedCache.addAndSaveItemsFromFeedFetchSuccess:
 * Merges a fetched feed page into the feed cache.
 */
val feedPageMergeMethod = findMethodDirect {
    findMethod {
        matcher {
            declaredClass(FEED_CACHE_CLASS)
            name = "addAndSaveItemsFromFeedFetchSuccess"
        }
    }.firstOrNull() ?: findMethod {
        matcher {
            declaredClass(FEED_CACHE_CLASS)
        }
    }.firstOrNull { method ->
        method.paramTypeNames.any { it.contains("List") } &&
            method.instructions.any { it.methodRef?.declaredClassName?.contains("addAndSaveItemsFromFeedFetchSuccess") == true }
    } ?: findMethod {
        matcher {
            declaredClass(FEED_CACHE_CLASS)
        }
    }.first { method ->
        method.paramTypeNames.any { it.contains("List") }
    }
}

/**
 * Additional For You suspend list writes in BarcelonaFeedCache (refresh, paging, append, rebuild)
 * that bypass addAndSaveItemsFromFeedFetchSuccess.
 */
val forYouListWriteMethods = findMethodListDirect {
    val merge = feedPageMergeMethod()
    val continuationType = merge.paramTypeNames.firstOrNull { it.contains("Continuation") }
        ?: merge.paramTypeNames.getOrNull(6)
    findMethod {
        matcher {
            declaredClass(FEED_CACHE_CLASS)
            returnType = "java.lang.Object"
        }
    }.filter { m ->
        !Modifier.isStatic(m.modifiers) &&
            !Modifier.isPrivate(m.modifiers) &&
            m.descriptor != merge.descriptor &&
            m.paramTypeNames.count { it == "java.util.List" } == 1 &&
            (continuationType == null || m.paramTypeNames.count { it == continuationType } == 1) &&
            m.paramTypeNames.none { it in CACHE_READ_ONLY_PARAMS } &&
            m.paramTypeNames.count { it == "int" } <= 1
    }
}

/**
 * Single-item suspend writes in BarcelonaFeedCache (add/insert after/swap single feed item).
 */
val forYouItemWriteMethods = findMethodListDirect {
    val mediaClassName = postModelClass().name
    val itemClass = feedPageMergeMethod().findItemClassName(mediaClassName) ?: return@findMethodListDirect emptyList()
    findMethod {
        matcher {
            declaredClass(FEED_CACHE_CLASS)
            returnType = "java.lang.Object"
        }
    }.filter { m ->
        !Modifier.isStatic(m.modifiers) &&
            !Modifier.isPrivate(m.modifiers) &&
            m.paramTypeNames.firstOrNull() == itemClass
    }
}

/**
 * Bare Unit-like singleton field returned by single-item cache writes on early exit.
 */
val forYouDoneUnitField = findFieldDirect {
    val writes = forYouItemWriteMethods()
    val perMethod = writes.map { write ->
        write.instructions.mapNotNull { inst ->
            if (inst.opcodeEnum != Opcode.SGET_OBJECT) return@mapNotNull null
            val field = inst.fieldRef ?: return@mapNotNull null
            if (field.typeName != field.declaredClassName) return@mapNotNull null
            val holder = field.declaredClass ?: return@mapNotNull null
            val isBareSingleton = holder.superClass?.name == "java.lang.Object" &&
                holder.interfaces.isEmpty() &&
                holder.fields.all { Modifier.isStatic(it.modifiers) } &&
                holder.fields.count { it.typeName == holder.name } == 1
            if (isBareSingleton) field else null
        }.distinctBy { it.descriptor }
    }
    val common = if (perMethod.isNotEmpty()) {
        val sharedDescriptors = perMethod.map { list -> list.map { it.descriptor }.toSet() }
            .reduce { acc, next -> acc intersect next }
        perMethod.flatten().firstOrNull { it.descriptor in sharedDescriptors }
    } else {
        null
    }
    common ?: perMethod.flatten().first()
}

private fun MethodData.hasNoPageCheck(): Boolean {
    val code = instructions.toList()
    return (0 until code.lastIndex).any { i ->
        code[i].opcodeEnum == Opcode.CHECK_CAST && code[i + 1].opcodeEnum == Opcode.IF_EQZ
    }
}

private fun org.luckypray.dexkit.DexKitBridge.isAdInsertResultType(typeName: String): Boolean {
    if (typeName == "java.lang.Integer") return true
    val cls = findClass { matcher { className(typeName) } }.singleOrNull() ?: return false
    return cls.superClass?.name == "java.lang.Enum" &&
        cls.methods.any { m ->
            m.name == "<clinit>" && m.instructions.any { it.string == NO_PAGE_ANSWER }
        }
}

/**
 * For You standalone single-ad insert method taking an object holding the item and an int position.
 * Supports <=455 inline caller, 456-458 BarcelonaFeedCacheHandler override, and 459+ BarcelonaFeedCache insert.
 */
val forYouAdInsertMethod = findMethodDirect {
    val sourceClass = findClass { matcher { className(FOR_YOU_LOCAL_SOURCE_CLASS) } }.singleOrNull()
    val handlerClass = findClass { matcher { className(FEED_CACHE_HANDLER_CLASS) } }.singleOrNull()
    if (sourceClass != null && handlerClass != null) {
        val declared = (listOf(sourceClass) + sourceClass.interfaces).flatMap { it.methods }.filter { m ->
            isAdInsertResultType(m.returnTypeName) &&
                m.paramTypeNames.size == 2 &&
                m.paramTypeNames[1] == "int" &&
                !m.paramTypeNames[0].startsWith("[")
        }.distinctBy { it.name + it.paramTypeNames.joinToString() }.firstOrNull()
        if (declared != null) {
            val resultType = declared.returnTypeName
            val override = handlerClass.methods.firstOrNull { m ->
                m.name == declared.name &&
                    m.returnTypeName == resultType &&
                    m.paramTypeNames == declared.paramTypeNames
            }
            if (override != null) {
                if (override.hasNoPageCheck()) {
                    return@findMethodDirect override
                }
                val forwardedRef = override.invokes.firstOrNull { ref ->
                    ref.declaredClassName == FEED_CACHE_CLASS &&
                        ref.returnTypeName == resultType &&
                        ref.paramTypeNames == declared.paramTypeNames
                }
                if (forwardedRef != null) {
                    val cacheInsert = findMethod {
                        matcher {
                            declaredClass(FEED_CACHE_CLASS)
                            name = forwardedRef.name
                            returnType = resultType
                            paramTypes(*declared.paramTypeNames.toTypedArray())
                        }
                    }.singleOrNull()
                    if (cacheInsert != null) {
                        return@findMethodDirect cacheInsert
                    }
                }
            }
        }
    }

    findClass {
        matcher {
            addField { type = FOR_YOU_LOCAL_SOURCE_CLASS }
        }
    }.findMethod {
        matcher {
            returnType = "java.lang.Integer"
        }
    }.first { m ->
        m.paramTypeNames.lastOrNull() == "int" &&
            m.instructions.any { inst ->
                inst.opcodeEnum == Opcode.CHECK_CAST && inst.classRef?.name == FEED_CACHE_HANDLER_CLASS
            }
    }
}

/**
 * Static result code (boxed Integer <=459, FEED_CACHE_EMPTY enum 460+) returned by
 * forYouAdInsertMethod when no page is present.
 */
val forYouAdInsertNoPageField = findFieldDirect {
    val insert = forYouAdInsertMethod()
    val resultType = insert.returnTypeName
    if (resultType != "java.lang.Integer") {
        val enumClinit = findClass { matcher { className(resultType) } }.singleOrNull()
            ?.methods?.firstOrNull { it.name == "<clinit>" }
        if (enumClinit != null) {
            val clinitCode = enumClinit.instructions.toList()
            val nameIdx = clinitCode.indexOfFirst {
                it.opcodeEnum == Opcode.CONST_STRING && it.string == NO_PAGE_ANSWER
            }
            if (nameIdx != -1) {
                val enumField = clinitCode.drop(nameIdx + 1).firstNotNullOfOrNull { inst ->
                    inst.takeIf { it.opcodeEnum == Opcode.SPUT_OBJECT }?.fieldRef?.takeIf {
                        it.typeName == resultType
                    }
                }
                if (enumField != null) return@findFieldDirect enumField
            }
        }
    }

    val code = insert.instructions.toList()
    val checkIdx = (0 until code.lastIndex).firstOrNull { i ->
        code[i].opcodeEnum == Opcode.CHECK_CAST && code[i + 1].opcodeEnum == Opcode.IF_EQZ
    }
    val afterCheck = if (checkIdx != null) code.drop(checkIdx + 2) else code
    afterCheck.firstNotNullOfOrNull { inst ->
        inst.takeIf { it.opcodeEnum == Opcode.SGET_OBJECT }?.fieldRef?.takeIf {
            it.typeName == resultType
        }
    } ?: code.firstNotNullOf { inst ->
        inst.takeIf { it.opcodeEnum == Opcode.SGET_OBJECT }?.fieldRef?.takeIf {
            it.typeName == resultType
        }
    }
}

/**
 * InjectedAdCheckFingerprint:
 * Threads' check of whether a post carries the "injected" block the server puts on an ad.
 * Static boolean method taking the post's fragment.
 * Uses 0x8669a9b0 and INJECTED_FIELD ("injected".hashCode()).
 */
internal object InjectedAdCheckFingerprint : Fingerprint(
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.STATIC, AccessFlags.FINAL),
    returnType = "Z",
    parameters = listOf("L"),
    filters = listOf(
        literal(0x8669a9b0.toInt()),
        literal(INJECTED_FIELD)
    )
)

/**
 * Media's own ad check method: the unique non-static boolean getter in Media
 * that invokes InjectedAdCheckFingerprint.
 */
val mediaIsAdMethod = findMethodDirect {
    val injected = InjectedAdCheckFingerprint()
    val mediaClassName = postModelClass().name
    findMethod {
        matcher {
            declaredClass(mediaClassName)
            returnType = "boolean"
            paramCount = 0
        }
    }.first { m ->
        !Modifier.isStatic(m.modifiers) &&
            m.invokes.any { it.declaredClassName == injected.declaredClassName && it.name == injected.name }
    }
}

/**
 * PermalinkAdFetchFingerprint:
 * Fetches ads for an opened post's replies (<=457 ThreadsPermalinkAdFetcher, 458+ RestPermalinkAdsRemoteDataSource).
 */
internal object PermalinkAdFetchFingerprint : Fingerprint(
    returnType = "Ljava/lang/Object;",
    strings = listOf(PERMALINK_ADS_PATH)
)

val permalinkAdResultConstructor = findMethodDirect {
    val fetchMethod = PermalinkAdFetchFingerprint()
    val initInstruction = fetchMethod.instructions.firstOrNull { inst ->
        val ref = inst.methodRef ?: return@firstOrNull false
        ref.isConstructor && ref.paramTypeNames.size == 2 &&
            ref.paramTypeNames[0].contains("List") &&
            ref.paramTypeNames[1] == "int"
    } ?: error("Constructor not found in PermalinkAdFetchMethod")
    initInstruction.methodRef!!
}

val adInjectorFingerprint = findMethodDirect {
    findMethod {
        matcher {
            strings("cross_surface_duplicate_ad", "Is ad pod")
            returnType = "boolean"
            paramCount = 3
            modifiers = Modifier.STATIC
        }
    }.firstOrNull() ?: findMethod {
        matcher {
            strings("Is ad pod")
            returnType = "boolean"
        }
    }.first()
}
