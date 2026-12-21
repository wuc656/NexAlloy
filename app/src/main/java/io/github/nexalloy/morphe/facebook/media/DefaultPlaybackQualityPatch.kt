package io.github.nexalloy.morphe.facebook.media

import app.morphe.extension.shared.Logger
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import io.github.nexalloy.morphe.Opcode
import io.github.nexalloy.morphe.facebook.settings.FacebookSettings
import io.github.nexalloy.morphe.findClassDirect
import io.github.nexalloy.morphe.findFieldDirect
import io.github.nexalloy.morphe.findMethodDirect
import io.github.nexalloy.morphe.findMethodListDirect
import io.github.nexalloy.morphe.opcodeEnum
import io.github.nexalloy.morphe.strings
import io.github.nexalloy.patch
import java.lang.reflect.Modifier
import java.util.concurrent.ConcurrentHashMap

private const val SET_CUSTOM_QUALITY = "HeroServicePlayer.setCustomQualityInternal"
private const val ABR_CONFIGURATION = "com.facebook.exoplayer.formatevaluator.configuration.AbrContextAwareConfiguration"
private const val QUALITY_TOKEN_PREFIX = "hushfacebook:playback_quality:"

val fbHeroSetCustomQualityMethod = findMethodDirect {
    findMethod {
        matcher {
            returnType = "void"
            strings(SET_CUSTOM_QUALITY)
        }
    }.single()
}

val fbDashEvaluatorClass = findClassDirect {
    val hero = fbHeroSetCustomQualityMethod()
    val candidate = hero.invokes.firstNotNullOfOrNull { call ->
        if (call.returnTypeName == "void" && call.paramTypeNames == listOf("java.lang.String")) {
            findClass { matcher { className(call.declaredClassName) } }.singleOrNull()?.takeIf { cls ->
                cls.methods.any { m -> m.name == "<init>" && ABR_CONFIGURATION in m.paramTypeNames }
            }
        } else null
    }
    if (candidate != null) return@findClassDirect candidate

    // Fallback when custom-quality setter is inlined into hero method
    val arrayField = hero.instructions.firstNotNullOf { insn ->
        if (insn.opcodeEnum == Opcode.IGET_OBJECT && insn.fieldRef?.typeName?.endsWith("[]") == true) {
            findClass { matcher { className(insn.fieldRef!!.declaredClassName) } }.singleOrNull()?.takeIf { cls ->
                cls.methods.any { m -> m.name == "<init>" && ABR_CONFIGURATION in m.paramTypeNames }
            }
        } else null
    }
    arrayField
}

val fbDashCustomQualitySetterMethods = findMethodListDirect {
    val hero = fbHeroSetCustomQualityMethod()
    val evalName = fbDashEvaluatorClass().name
    val setter = hero.invokes.firstOrNull {
        it.declaredClassName == evalName &&
            it.returnTypeName == "void" &&
            it.paramTypeNames == listOf("java.lang.String")
    } ?: return@findMethodListDirect listOf(hero)

    findMethod {
        matcher {
            declaredClass(evalName)
            name = setter.name
            returnType = "void"
            paramTypes("java.lang.String")
        }
    }
}

val fbDashFormatsField = findFieldDirect {
    val evalName = fbDashEvaluatorClass().name
    val reader = fbDashCustomQualitySetterMethods().first()
    reader.instructions.first {
        it.opcodeEnum == Opcode.IGET_OBJECT &&
            it.fieldRef?.declaredClassName == evalName &&
            it.fieldRef?.typeName?.endsWith("[]") == true
    }.fieldRef!!
}

val fbDashFormatLabelMethod = findMethodDirect {
    val formatClass = fbDashFormatsField().typeName.removeSuffix("[]")
    val reader = fbDashCustomQualitySetterMethods().first()
    val ref = reader.invokes.first {
        it.paramTypeNames == listOf(formatClass) &&
            it.returnTypeName != "void" &&
            it.returnTypeName != "boolean" &&
            it.returnTypeName != "int"
    }
    findMethod {
        matcher {
            declaredClass(ref.declaredClassName)
            name = ref.name
            returnType = ref.returnTypeName
            paramTypes(formatClass)
        }
    }.single()
}

val fbDashPreselectedLabelField = findFieldDirect {
    val evaluator = fbDashEvaluatorClass()
    val setterNames = fbDashCustomQualitySetterMethods().map { it.name }.toSet()
    val initWritten = evaluator.methods
        .filter { it.name == "<init>" }
        .flatMap { it.instructions.toList() }
        .filter { it.opcodeEnum == Opcode.IPUT_OBJECT && it.fieldRef?.declaredClassName == evaluator.name && it.fieldRef?.typeName == "java.lang.String" }
        .mapNotNull { it.fieldRef?.name }
        .toSet()

    evaluator.methods
        .filter { it.name != "<init>" && it.name !in setterNames }
        .flatMap { it.instructions.toList() }
        .first {
            it.opcodeEnum == Opcode.IGET_OBJECT &&
                it.fieldRef?.declaredClassName == evaluator.name &&
                it.fieldRef?.typeName == "java.lang.String" &&
                it.fieldRef?.name in initWritten
        }.fieldRef!!
}

val DefaultPlaybackQuality = patch(
    name = "Default playback quality",
    description = "Plays videos, reels and video stories at the quality you choose in Hushfacebook's settings.",
) {
    val evaluatorClass = runCatching { ::fbDashEvaluatorClass.clazz }.getOrNull() ?: return@patch
    val preselectedField = runCatching { ::fbDashPreselectedLabelField.field.apply { isAccessible = true } }.getOrNull() ?: return@patch
    val formatsField = runCatching { ::fbDashFormatsField.field.apply { isAccessible = true } }.getOrNull() ?: return@patch
    val labelMethod = runCatching { ::fbDashFormatLabelMethod.method.apply { isAccessible = true } }.getOrNull() ?: return@patch
    val labelStringFieldCache = ConcurrentHashMap<Class<*>, java.lang.reflect.Field?>()

    fun extractLabel(format: Any): String? {
        val raw = runCatching { labelMethod.invoke(null, format) }.getOrNull() ?: return null
        if (raw is String) return raw
        val f = labelStringFieldCache.computeIfAbsent(raw.javaClass) { cls ->
            cls.declaredFields.firstOrNull {
                !Modifier.isStatic(it.modifiers) && it.type == String::class.java
            }?.apply { isAccessible = true }
        }
        return runCatching { f?.get(raw) as? String }.getOrNull()
    }

    runCatching {
        XposedBridge.hookAllConstructors(evaluatorClass, object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam) {
                if (!FacebookSettings.isEnabled(FacebookSettings.KEY_DEFAULT_PLAYBACK_QUALITY)) return
                val savedQualityStr = FacebookSettings.getString(
                    FacebookSettings.KEY_PLAYBACK_QUALITY,
                    PlaybackQuality.HIGHEST.fileValue
                )
                val preferred = PlaybackQuality.fromFile(savedQualityStr)
                if (preferred == PlaybackQuality.AUTO) return
                val instance = param.thisObject ?: return
                runCatching {
                    if (preselectedField.get(instance) == null) {
                        preselectedField.set(instance, QUALITY_TOKEN_PREFIX + preferred.fileValue)
                    }
                }
            }
        })
    }

    runCatching {
        ::fbDashCustomQualitySetterMethods.dexMethodList.forEach { setter ->
            runCatching {
                setter.hookMethod(object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        val arg = param.args.firstOrNull() as? String ?: return
                        if (!arg.startsWith(QUALITY_TOKEN_PREFIX)) return
                        val quality = PlaybackQuality.fromFile(arg.removePrefix(QUALITY_TOKEN_PREFIX))
                        if (quality == PlaybackQuality.AUTO) {
                            param.args[0] = null
                            return
                        }
                        val formats = runCatching { formatsField.get(param.thisObject) as? Array<*> }.getOrNull()
                        val labels = formats?.mapNotNull { fmt -> fmt?.let(::extractLabel) }.orEmpty()
                        val picked = quality.pick(labels)
                        param.args[0] = picked
                        Logger.printDebug { "DefaultPlaybackQuality: Picked '$picked' (${quality.fileValue}) from $labels" }
                    }
                })
            }
        }
    }
}
