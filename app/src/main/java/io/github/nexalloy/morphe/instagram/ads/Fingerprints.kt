package io.github.nexalloy.morphe.instagram.ads

import io.github.nexalloy.FingerprintNotApplicableException
import io.github.nexalloy.morphe.Opcode
import io.github.nexalloy.morphe.findClassDirect
import io.github.nexalloy.morphe.findFieldDirect
import io.github.nexalloy.morphe.findFieldListDirect
import io.github.nexalloy.morphe.findMethodDirect
import io.github.nexalloy.morphe.findMethodListDirect
import io.github.nexalloy.morphe.opcodeEnum
import io.github.nexalloy.morphe.strings
import org.luckypray.dexkit.result.FieldData
import org.luckypray.dexkit.result.MethodData
import java.lang.reflect.Modifier

internal val INJECTED_HASH = "injected".hashCode().toLong()

private const val NAMED_MEDIA_CLASS = "com.instagram.feed.media.Media"
private const val LIVE_TREE_CLASS = "com.instagram.pando.livetree.LiveTreeJNI"
private const val MEDIA_SCHEMA_TYPE = "XDTMediaDict"

private val PRIMITIVE_OR_STRING_TYPES = setOf(
    "void", "boolean", "byte", "short", "char", "int", "long", "float", "double",
    "java.lang.String"
)

private val BUNDLE_CLASSES = setOf("android.os.BaseBundle", "android.os.Bundle")

val adInjectorFingerprint = findMethodDirect {
    findMethod {
        matcher {
            strings("cross_surface_duplicate_ad", "Is ad pod")
            returnType = "boolean"
            paramCount = 3
            modifiers = Modifier.STATIC
        }
    }.single()
}

/**
 * The parser that reads one home feed item from Instagram's JSON ("media_or_ad", "clips_netego").
 */
val feedItemParserFingerprint = findMethodDirect {
    findMethod {
        matcher {
            strings("media_or_ad", "clips_netego")
            returnType = "java.lang.Object"
            paramCount = 1
        }
    }.single()
}

/**
 * Media model class (named com.instagram.feed.media.Media <=457, obfuscated by Redex in 458+).
 */
val mediaModelClass = findClassDirect {
    findClass {
        matcher { className(NAMED_MEDIA_CLASS) }
    }.singleOrNull() ?: findMethod {
        matcher {
            name = "<init>"
            strings(MEDIA_SCHEMA_TYPE)
            addInvoke {
                declaredClass(LIVE_TREE_CLASS)
                name = "create"
            }
        }
    }.first { ctor ->
        val code = ctor.instructions.toList()
        code.indices.any { at ->
            code[at].string == MEDIA_SCHEMA_TYPE &&
                code.getOrNull(at + 1)?.methodRef?.let {
                    it.declaredClassName == LIVE_TREE_CLASS && it.name == "create"
                } == true
        }
    }.declaredClass!!
}

/**
 * Media's getter for its "injected" ad details object (<=457; excludes String tracking-token getter added in 454+).
 */
val mediaAdDetailsGetter = findMethodDirect {
    findMethod {
        matcher {
            declaredClass(mediaModelClass().name)
            paramCount = 0
            usingNumbers(INJECTED_HASH)
        }
    }.firstOrNull { m ->
        !Modifier.isStatic(m.modifiers) &&
            m.returnTypeName !in PRIMITIVE_OR_STRING_TYPES &&
            !m.returnTypeName.startsWith("[")
    } ?: throw FingerprintNotApplicableException("Media ad details moved to held fields on Instagram 458+")
}

private fun org.luckypray.dexkit.DexKitBridge.findHeldAdDetailsFields(): Pair<FieldData, FieldData> {
    val mediaClass = mediaModelClass()
    val mediaName = mediaClass.name
    val candidates = mediaClass.methods.filter { m ->
        Modifier.isStatic(m.modifiers) &&
            m.returnTypeName == "void" &&
            m.paramTypeNames == listOf(mediaName, "int[]")
    }.toMutableList()
    val partsByName = mediaClass.methods.filter { m ->
        Modifier.isStatic(m.modifiers) &&
            m.returnTypeName == "void" &&
            m.paramTypeNames == listOf(mediaName, "int")
    }.associateBy { it.name }
    var idx = 0
    while (idx < candidates.size) {
        val current = candidates[idx++]
        current.invokes.forEach { call ->
            if (call.declaredClassName == mediaName && call.returnTypeName == "void" &&
                call.paramTypeNames == listOf(mediaName, "int")
            ) {
                val part = partsByName[call.name]
                if (part != null && candidates.none { it.name == part.name }) {
                    candidates += part
                }
            }
        }
    }

    val refreshNames = candidates.map { it.name }.toSet()
    val refreshWithHash = findMethod {
        matcher {
            declaredClass(mediaName)
            returnType = "void"
            usingNumbers(INJECTED_HASH)
        }
    }.filter { it.name in refreshNames }

    fun MethodData.asksTree(at: Int): Boolean {
        val ref = instructions.getOrNull(at)?.methodRef ?: return false
        return ref.declaredClassName == LIVE_TREE_CLASS && ref.name.endsWith("ByHashCode")
    }

    for (method in refreshWithHash) {
        val code = method.instructions.toList()
        for (at in code.indices) {
            if (code[at].literal != INJECTED_HASH) continue
            val askIdx = (at + 1..minOf(code.lastIndex, at + 8)).firstOrNull { method.asksTree(it) } ?: continue
            val holder = (maxOf(0, at - 8) until askIdx).map { code[it] }.lastOrNull { step ->
                step.opcodeEnum == Opcode.IGET_OBJECT &&
                    step.fieldRef?.let { it.declaredClassName == mediaName && it.typeName != LIVE_TREE_CLASS } == true
            }?.fieldRef ?: continue
            val writeIdx = (askIdx + 1..minOf(code.lastIndex, askIdx + 40))
                .takeWhile { !method.asksTree(it) }
                .firstOrNull { i ->
                    code[i].opcodeEnum == Opcode.IPUT_OBJECT &&
                        code[i].fieldRef?.declaredClassName == holder.typeName
                } ?: continue
            val valueField = code[writeIdx].fieldRef ?: continue
            return holder to valueField
        }
    }
    error("Held 'injected' ad details field not found in $mediaName")
}

/**
 * 458+ Media holder object field storing cached parsed tree fields.
 */
val mediaAdDetailsHolderField = findFieldDirect { findHeldAdDetailsFields().first }

/**
 * 458+ holder value field populated for the "injected" ad details hash.
 */
val mediaAdDetailsValueField = findFieldDirect { findHeldAdDetailsFields().second }

private val COMMENT_CARD_TYPE_KEYS = listOf("ad_card_type", "organic_card_type")

private fun org.luckypray.dexkit.DexKitBridge.findBundlePutFields(
    key: String,
    putMethodName: String,
    getOpcode: Opcode,
): List<org.luckypray.dexkit.result.FieldData> {
    val methods = findMethod {
        matcher {
            strings(key)
        }
    }
    return methods.mapNotNull { method ->
        val code = method.instructions.toList()
        var found: org.luckypray.dexkit.result.FieldData? = null
        for (at in code.indices) {
            if (code[at].string != key) continue
            val callIdx = ((at + 1)..minOf(code.lastIndex, at + 12)).firstOrNull { i ->
                val ref = code[i].methodRef ?: return@firstOrNull false
                ref.name == putMethodName && ref.declaredClassName in BUNDLE_CLASSES
            } ?: continue
            val getIdx = (callIdx - 1 downTo maxOf(0, callIdx - 8)).firstOrNull { i ->
                code[i].opcodeEnum == getOpcode
            } ?: continue
            found = code[getIdx].fieldRef
            if (found != null) break
        }
        found
    }
}

/**
 * Boolean field in Instagram's comments-sheet settings serialized into Bundle under "enable_comment_ads".
 */
val commentAdsFlagField = findFieldDirect {
    findBundlePutFields("enable_comment_ads", "putBoolean", Opcode.IGET_BOOLEAN).first()
}

/**
 * String fields in Instagram's comments-sheet settings holding top card types
 * ("ad_card_type" / "organic_card_type").
 */
val commentCardTypeFields = findFieldListDirect {
    COMMENT_CARD_TYPE_KEYS.flatMap { key ->
        findBundlePutFields(key, "putString", Opcode.IGET_OBJECT)
    }.distinctBy { it.descriptor }
}

/**
 * Methods serializing "enable_comment_ads" into a Bundle via putBoolean.
 */
val commentAdsBundleWriters = findMethodListDirect {
    findMethod {
        matcher {
            strings("enable_comment_ads")
        }
    }.filter { m ->
        m.invokes.any { it.name == "putBoolean" && it.declaredClassName in BUNDLE_CLASSES }
    }
}
