package io.github.nexalloy.morphe.facebook.ads

import app.morphe.extension.shared.Logger
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import io.github.nexalloy.morphe.Opcode
import io.github.nexalloy.morphe.facebook.settings.FacebookSettings
import io.github.nexalloy.morphe.findMethodDirect
import io.github.nexalloy.morphe.opcodeEnum
import io.github.nexalloy.morphe.strings
import io.github.nexalloy.patch
import java.lang.reflect.Modifier

private const val AFFILIATE_PLUGIN =
    "com.facebook.feedback.comments.plugins.indicatorpill.organicaffiliatefloatingcta.OrganicAffiliateFloatingCtaPlugin"
private const val INTEREST_PROMPT = "INTERESTED_OR_NOT_INTERESTED_BUMPER"
private const val AFFILIATE_EYEBROW = "AFFILIATE_EYEBROW"

/**
 * Matches the static footer-id helper called by feed video plugins (`isFooterHidden$*`).
 */
val affiliateFeedFooterIdMethod = findMethodDirect {
    val footerHiddenMethods = findMethod {
        matcher {
            returnType = "boolean"
            name("isFooterHidden$", org.luckypray.dexkit.query.enums.StringMatchType.StartsWith)
        }
    }
    val ref = footerHiddenMethods.firstNotNullOf { method ->
        val stringInvokes = method.invokes.filter {
            it.returnTypeName == "java.lang.String"
        }.distinctBy { it.descriptor }
        stringInvokes.singleOrNull()
    }
    findMethod {
        matcher {
            declaredClass(ref.declaredClassName)
            name = ref.name
            returnType = "java.lang.String"
            paramTypes(*ref.paramTypeNames.toTypedArray())
        }
    }.single { Modifier.isStatic(it.modifiers) }
}

/**
 * Matches the static boolean predicate gating AFFILIATE_EYEBROW overlay insertion on Reels.
 */
val reelAffiliateCardPredicateMethod = findMethodDirect {
    val overlayEnum = findClass {
        matcher {
            superClass("java.lang.Enum")
            addMethod {
                name = "<clinit>"
                strings(INTEREST_PROMPT, AFFILIATE_EYEBROW)
            }
        }
    }.single()

    val clinit = overlayEnum.methods.first { it.name == "<clinit>" }
    val clinitCode = clinit.instructions.toList()
    val strIndex = clinitCode.indexOfFirst { it.string == AFFILIATE_EYEBROW }
    require(strIndex >= 0) { "$AFFILIATE_EYEBROW not found in ${overlayEnum.name}.<clinit>" }

    val eyebrowField = clinitCode.drop(strIndex + 1).firstNotNullOf { inst ->
        if (inst.opcodeEnum != Opcode.SPUT_OBJECT) return@firstNotNullOf null
        inst.fieldRef?.takeIf { it.declaredClassName == overlayEnum.name }
    }

    val holding = findMethod {
        matcher {
            addUsingField {
                declaredClass(overlayEnum.name)
                name = eyebrowField.name
            }
        }
    }

    val predicateRef = holding.firstNotNullOf { m ->
        val code = m.instructions.toList()
        var found: org.luckypray.dexkit.result.MethodData? = null
        for (i in 3 until code.lastIndex) {
            if (code[i].opcodeEnum != Opcode.SGET_OBJECT) continue
            if (code[i].fieldRef?.descriptor != eyebrowField.descriptor) continue
            if (code[i + 1].methodRef?.name != "add") continue
            if (code[i - 2].opcodeEnum != Opcode.MOVE_RESULT || code[i - 1].opcodeEnum != Opcode.IF_EQZ) continue
            val call = code[i - 3].methodRef ?: continue
            if (call.returnTypeName == "boolean" && Modifier.isStatic(call.modifiers)) {
                found = call
                break
            }
        }
        found
    }

    predicateRef
}

val HideAffiliateLinks = patch(
    name = "Hide affiliate product links",
    description = "Removes the product cards of affiliate shop links from reels, feed posts and the comment sheet.",
) {
    // 1. Comment sheet floating card
    runCatching {
        val plugin = runCatching { classLoader.loadClass(AFFILIATE_PLUGIN) }.getOrNull() ?: return@runCatching
        val readers = plugin.declaredMethods.filter {
            Modifier.isStatic(it.modifiers) && it.parameterTypes.size == 1 && !it.returnType.isPrimitive
        }
        readers.forEach { method ->
            XposedBridge.hookMethod(method, object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    if (!FacebookSettings.isEnabled(FacebookSettings.KEY_HIDE_AFFILIATE_LINKS, true)) return
                    Logger.printDebug { "Hide affiliate links: Blocked floating card" }
                    param.result = null
                }
            })
        }
    }

    // 2. Feed post video footer affiliate card
    runCatching {
        ::affiliateFeedFooterIdMethod.hookMethod(object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                if (!FacebookSettings.isEnabled(FacebookSettings.KEY_HIDE_AFFILIATE_LINKS, true)) return
                Logger.printDebug { "Hide affiliate links: Suppressed feed product footer" }
                param.result = null
            }
        })
    }

    // 3. Reels overlay affiliate card
    runCatching {
        ::reelAffiliateCardPredicateMethod.hookMethod(object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                if (!FacebookSettings.isEnabled(FacebookSettings.KEY_HIDE_AFFILIATE_LINKS, true)) return
                Logger.printDebug { "Hide affiliate links: Suppressed reel overlay card" }
                param.result = false
            }
        })
    }
}
