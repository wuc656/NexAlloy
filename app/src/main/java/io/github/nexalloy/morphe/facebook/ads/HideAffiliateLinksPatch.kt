package io.github.nexalloy.morphe.facebook.ads

import app.morphe.extension.shared.Logger
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import io.github.nexalloy.morphe.Opcode
import io.github.nexalloy.morphe.facebook.settings.FacebookSettings
import io.github.nexalloy.morphe.findMethodDirect
import io.github.nexalloy.morphe.findMethodListDirect
import io.github.nexalloy.morphe.opcodeEnum
import io.github.nexalloy.morphe.string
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
 * Matches the static boolean predicate(s) gating AFFILIATE_EYEBROW overlay insertion on Reels
 * (including 585..590+ sibling predicates such as hasAffiliateRecPill).
 */
val reelAffiliateCardPredicateMethods = findMethodListDirect {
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

    val found = mutableListOf<org.luckypray.dexkit.result.MethodData>()
    for (m in holding) {
        val code = m.instructions.toList()
        for (i in 0 until code.lastIndex) {
            if (code[i].opcodeEnum != Opcode.SGET_OBJECT) continue
            if (code[i].fieldRef?.descriptor != eyebrowField.descriptor) continue
            if (code[i + 1].methodRef?.name != "add") continue
            for (j in i - 1 downTo maxOf(0, i - 25)) {
                val inst = code[j]
                if (inst.opcodeEnum == Opcode.SGET_OBJECT && inst.fieldRef?.declaredClassName == overlayEnum.name) break
                val call = inst.methodRef ?: continue
                if (call.name == "add") break
                if ((inst.opcodeEnum == Opcode.INVOKE_STATIC || inst.opcodeEnum == Opcode.INVOKE_STATIC_RANGE) &&
                    call.returnTypeName == "boolean" &&
                    Modifier.isStatic(call.modifiers)
                ) {
                    found += call
                }
            }
        }
    }
    found.distinctBy { it.descriptor }
}

/**
 * 586+ comment sheet indicator-pill descriptor table (`static (int) -> PluginDescriptor`) referencing
 * OrganicAffiliateFloatingCtaPlugin when no direct static helper remains on the plugin class itself.
 */
val commentAffiliateGateMethods = findMethodListDirect {
    val pluginClass = findClass {
        matcher {
            className(AFFILIATE_PLUGIN)
        }
    }.singleOrNull() ?: return@findMethodListDirect emptyList()
    val hasLegacyStaticReader = pluginClass.methods.any { m ->
        Modifier.isStatic(m.modifiers) &&
            m.paramTypeNames.isNotEmpty() &&
            !m.returnTypeName.let { it == "void" || it in setOf("int", "long", "float", "double", "char", "byte", "short") }
    }
    if (hasLegacyStaticReader) return@findMethodListDirect emptyList()

    val table = findMethod {
        matcher {
            returnType = "java.lang.String"
            paramTypes("int")
            strings(AFFILIATE_PLUGIN)
        }
    }.firstOrNull { Modifier.isStatic(it.modifiers) }
        ?: findMethod {
            matcher {
                paramTypes("int")
                addUsingField {
                    declaredClass(AFFILIATE_PLUGIN)
                }
            }
        }.firstOrNull { Modifier.isStatic(it.modifiers) && it.returnTypeName != "void" }
        ?: return@findMethodListDirect emptyList()

    val gateClass = findClass { matcher { className(table.declaredClassName) } }.single()
    val gates = gateClass.methods.filter { m ->
        Modifier.isStatic(m.modifiers) && m.returnTypeName == "boolean" && m.paramTypeNames.lastOrNull() == "int"
    }
    listOf(table) + gates
}

val HideAffiliateLinks = patch(
    name = "Hide affiliate product links",
    description = "Removes the product cards of affiliate shop links from reels, feed posts and the comment sheet.",
) {
    // 1. Comment sheet floating card
    runCatching {
        val plugin = runCatching { classLoader.loadClass(AFFILIATE_PLUGIN) }.getOrNull() ?: return@runCatching
        val readers = plugin.declaredMethods.filter {
            Modifier.isStatic(it.modifiers) && it.parameterTypes.isNotEmpty() &&
                (it.returnType == Boolean::class.javaPrimitiveType || (!it.returnType.isPrimitive && it.parameterTypes.size == 1))
        }
        if (readers.isNotEmpty()) {
            readers.forEach { method ->
                val isBool = method.returnType == Boolean::class.javaPrimitiveType
                XposedBridge.hookMethod(method, object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        if (!FacebookSettings.isEnabled(FacebookSettings.KEY_HIDE_AFFILIATE_LINKS, true)) return
                        Logger.printDebug { "Hide affiliate links: Blocked floating card" }
                        param.result = if (isBool) false else null
                    }
                })
            }
        } else {
            val tableAndGates = ::commentAffiliateGateMethods.dexMethodList
            val table = tableAndGates.firstOrNull()?.toMethod()?.apply { isAccessible = true }
            if (table != null) {
                val targetIndex = if (table.returnType == String::class.java) {
                    (0..32).firstOrNull { i ->
                        runCatching { table.invoke(null, i) == AFFILIATE_PLUGIN }.getOrDefault(false)
                    }
                } else {
                    val pluginFieldVal = plugin.declaredFields.firstOrNull { f ->
                        Modifier.isStatic(f.modifiers) && f.type == table.returnType
                    }?.apply { isAccessible = true }?.get(null)
                    if (pluginFieldVal != null) {
                        (0..32).firstOrNull { i ->
                            runCatching { table.invoke(null, i) == pluginFieldVal }.getOrDefault(false)
                        }
                    } else null
                }
                if (targetIndex != null) {
                    tableAndGates.drop(1).forEach { gate ->
                        runCatching {
                            gate.hookMethod {
                                before { param ->
                                    if (!FacebookSettings.isEnabled(FacebookSettings.KEY_HIDE_AFFILIATE_LINKS, true)) return@before
                                    if (param.args.lastOrNull() == targetIndex) {
                                        Logger.printDebug { "Hide affiliate links: Blocked floating card gate ($targetIndex)" }
                                        param.result = false
                                    }
                                }
                            }
                        }
                    }
                }
            }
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
        ::reelAffiliateCardPredicateMethods.dexMethodList.forEach { predicate ->
            runCatching {
                predicate.hookMethod {
                    before { param ->
                        if (!FacebookSettings.isEnabled(FacebookSettings.KEY_HIDE_AFFILIATE_LINKS, true)) return@before
                        Logger.printDebug { "Hide affiliate links: Suppressed reel overlay card" }
                        param.result = false
                    }
                }
            }
        }
    }
}
