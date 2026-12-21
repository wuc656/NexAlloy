package io.github.nexalloy.morphe.facebook.feed

import app.morphe.extension.shared.Logger
import de.robv.android.xposed.XC_MethodHook
import io.github.nexalloy.morphe.Opcode
import io.github.nexalloy.morphe.facebook.settings.FacebookSettings
import io.github.nexalloy.morphe.findFieldDirect
import io.github.nexalloy.morphe.findMethodDirect
import io.github.nexalloy.morphe.findMethodListDirect
import io.github.nexalloy.morphe.opcodeEnum
import io.github.nexalloy.morphe.strings
import io.github.nexalloy.patch
import io.github.nexalloy.scopedHook
import java.lang.reflect.Modifier

private const val CYCLING_LOG = "in_cycling_experiment"
private const val CYCLING_COUNT_LOG = "subtitle_cycling_text_count"
private const val CYCLING_CHECK_TRACE = "in_cycling_experiment_check"

/**
 * Matches the FDSPostHeaderSubtitle render method that logs
 * both "in_cycling_experiment" and "subtitle_cycling_text_count".
 */
val fbSubtitleCyclingRenderMethod = findMethodDirect {
    findMethod {
        matcher {
            strings(CYCLING_LOG, CYCLING_COUNT_LOG)
        }
    }.single()
}

val fbSubtitleModelField = findFieldDirect {
    val render = fbSubtitleCyclingRenderMethod()
    render.instructions.first {
        it.opcodeEnum == Opcode.IGET_OBJECT &&
            it.fieldRef?.declaredClassName == render.declaredClassName
    }.fieldRef!!
}

val fbSubtitleForceCyclingField = findFieldDirect {
    val render = fbSubtitleCyclingRenderMethod()
    val modelType = fbSubtitleModelField().typeName
    val code = render.instructions.toList()
    val logIdx = code.indexOfFirst { it.string == CYCLING_LOG }
    val endIdx = if (logIdx > 0) logIdx else code.size
    (0 until endIdx).firstNotNullOf { i ->
        code[i].takeIf {
            it.opcodeEnum == Opcode.IGET_BOOLEAN && it.fieldRef?.declaredClassName == modelType
        }?.fieldRef
    }
}

val fbSubtitleCyclingMcMethod = findMethodDirect {
    val ref = fbSubtitleCyclingRenderMethod().invokes.first {
        it.returnTypeName == "boolean" &&
            it.paramTypeNames == listOf("java.lang.Object", "long")
    }
    findMethod {
        matcher {
            declaredClass(ref.declaredClassName)
            name = ref.name
            returnType = "boolean"
            paramTypes("java.lang.Object", "long")
        }
    }.single()
}

val fbSubtitleCyclingTraceMethods = findMethodListDirect {
    val ref = fbSubtitleCyclingRenderMethod().invokes.firstOrNull {
        it.returnTypeName == "java.lang.Object" &&
            it.paramTypeNames == listOf("java.lang.String", "kotlin.jvm.functions.Function0")
    } ?: return@findMethodListDirect emptyList()

    val impls = findMethod {
        matcher {
            name = ref.name
            returnType = "java.lang.Object"
            paramTypes("java.lang.String", "kotlin.jvm.functions.Function0")
            declaredClass {
                addInterface(ref.declaredClassName)
            }
        }
    }.filter { !Modifier.isAbstract(it.modifiers) }
    impls
}

/**
 * Keep post dates:
 * Keeps the date under the poster's name. Facebook's newer post header can swap
 * that line for rotating details or go blank. With this on, forces the header to
 * stay on its static one-line date presentation.
 */
val KeepPostDates = patch(
    name = "Keep post dates",
    description = "Keeps the date under the poster's name. Prevents the subtitle from swapping to rotating details.",
) {
    runCatching {
        val modelField = ::fbSubtitleModelField.field.apply { isAccessible = true }
        val forceCyclingField = ::fbSubtitleForceCyclingField.field.apply { isAccessible = true }

        ::fbSubtitleCyclingRenderMethod.hookMethod(object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                if (!FacebookSettings.isEnabled(FacebookSettings.KEY_KEEP_POST_DATES)) return
                val model = runCatching { modelField.get(param.thisObject) }.getOrNull() ?: return
                runCatching {
                    if (forceCyclingField.getBoolean(model)) {
                        forceCyclingField.setBoolean(model, false)
                        Logger.printDebug { "KeepPostDates: Disabled subtitle cycling on model" }
                    }
                }
            }
        })
    }

    runCatching {
        val mcMethod = ::fbSubtitleCyclingMcMethod.method
        ::fbSubtitleCyclingRenderMethod.hookMethod(
            scopedHook(mcMethod) {
                before { param ->
                    if (FacebookSettings.isEnabled(FacebookSettings.KEY_KEEP_POST_DATES)) {
                        param.result = false
                    }
                }
            }
        )
    }

    runCatching {
        ::fbSubtitleCyclingTraceMethods.dexMethodList.forEach { traceMethod ->
            runCatching {
                ::fbSubtitleCyclingRenderMethod.hookMethod(
                    scopedHook(traceMethod.toMethod()) {
                        before { param ->
                            if (FacebookSettings.isEnabled(FacebookSettings.KEY_KEEP_POST_DATES) &&
                                param.args.getOrNull(0) == CYCLING_CHECK_TRACE
                            ) {
                                param.result = java.lang.Boolean.FALSE
                            }
                        }
                    }
                )
            }
        }
    }
}
