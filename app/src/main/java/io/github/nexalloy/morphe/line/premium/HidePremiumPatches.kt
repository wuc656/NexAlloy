package io.github.nexalloy.morphe.line.premium

import app.morphe.extension.shared.Logger
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import io.github.nexalloy.morphe.Opcode
import io.github.nexalloy.morphe.findMethodDirect
import io.github.nexalloy.morphe.findMethodListDirect
import io.github.nexalloy.morphe.line.shared.LineHomeModuleFilter
import io.github.nexalloy.morphe.line.shared.lineHomePageDataClass
import io.github.nexalloy.morphe.opcodeEnum
import io.github.nexalloy.morphe.strings
import io.github.nexalloy.patch

val linePremiumMarketGateMethod = findMethodDirect {
    val facade = findMethod {
        matcher {
            returnType = "java.lang.Object"
            paramTypes("com.linecorp.line.lyppremium.impl.worker.PremiumStateBatchedSyncWorker\$b")
            addUsingField { name = "FEATURE_UNAVAILABLE" }
        }
    }.single()

    val code = facade.instructions.toList()
    val invokes = code.withIndex().filter { (_, insn) ->
        insn.opcodeEnum == Opcode.INVOKE_VIRTUAL || insn.opcodeEnum == Opcode.INVOKE_VIRTUAL_RANGE
    }
    val dCall = invokes[1].value.methodRef!!
    findMethod {
        matcher {
            declaredClass(dCall.declaredClassName)
            name = dCall.name
            returnType = "boolean"
            paramCount = 0
        }
    }.single()
}

val linePremiumBackupGateMethod = findMethodDirect {
    val facadeCls = findClass {
        matcher {
            addMethod {
                strings("InitialBackupRestore")
            }
        }
    }.first { cls ->
        cls.methods.any { m ->
            m.returnTypeName == "boolean" &&
                m.paramTypeNames.isEmpty() &&
                m.instructions.toList().let { code ->
                    code.size > 1 &&
                        code[0].opcodeEnum == Opcode.IGET_OBJECT &&
                        code[1].methodRef?.let { it.name == "invoke" && it.returnTypeName == "java.lang.Object" } == true
                }
        }
    }
    facadeCls.methods.single { m ->
        m.returnTypeName == "boolean" &&
            m.paramTypeNames.isEmpty() &&
            m.instructions.toList().let { code ->
                code.size > 1 &&
                    code[0].opcodeEnum == Opcode.IGET_OBJECT &&
                    code[1].methodRef?.let { it.name == "invoke" && it.returnTypeName == "java.lang.Object" } == true
            }
    }
}

val lineCmsPopupGateMethods = findMethodListDirect {
    val results = mutableListOf<org.luckypray.dexkit.result.MethodData>()

    val fontConfig = findMethod {
        matcher {
            name = "toString"
            returnType = "java.lang.String"
            strings("PremiumFontConfiguration(isPremiumFontAvailable=")
        }
    }.singleOrNull()
    if (fontConfig != null) {
        val lastBoolField = fontConfig.instructions.toList()
            .lastOrNull { it.opcodeEnum == Opcode.IGET_BOOLEAN }?.fieldRef
        if (lastBoolField != null) {
            findMethod {
                matcher {
                    declaredClass(fontConfig.declaredClassName)
                    returnType = "boolean"
                    paramCount = 0
                    addUsingField {
                        declaredClass(lastBoolField.declaredClassName)
                        name = lastBoolField.name
                    }
                }
            }.singleOrNull()?.let { results += it }
        }
    }

    val cmsPopupConfig = findMethod {
        matcher {
            name = "toString"
            returnType = "java.lang.String"
            strings("CmsPopupConfiguration(isCmsPopupEnabled=")
        }
    }.singleOrNull()
    if (cmsPopupConfig != null) {
        findMethod {
            matcher {
                declaredClass(cmsPopupConfig.declaredClassName)
                returnType = "boolean"
                paramCount = 0
            }
        }.singleOrNull()?.let { results += it }
    }
    results.distinctBy { it.descriptor }
}

val lineFontSlimBannerStateClass = io.github.nexalloy.morphe.findClassDirect {
    findMethod {
        matcher {
            name = "<init>"
        }
    }
    findMethod {
        matcher {
            name = "toString"
            returnType = "java.lang.String"
            strings("SlimBannerState(isVisible=")
        }
    }.single().let { m ->
        findClass { matcher { className(m.declaredClassName) } }.single()
    }
}

val DisableLinePremium = patch(
    name = "Disable LINE Premium",
    description = "Hides LINE Premium upsells, badges, font promo banners, and Home recommendations.",
    use = false
) {
    val falseHook = object : XC_MethodHook() {
        override fun beforeHookedMethod(param: MethodHookParam) {
            param.result = false
        }
    }

    runCatching { ::linePremiumMarketGateMethod.hookMethod(falseHook) }
    runCatching { ::linePremiumBackupGateMethod.hookMethod(falseHook) }
    runCatching {
        ::lineCmsPopupGateMethods.dexMethodList.forEach { m ->
            runCatching { XposedBridge.hookMethod(m.toMethod(), falseHook) }
        }
    }
    runCatching {
        val bannerClass = ::lineFontSlimBannerStateClass.clazz
        bannerClass.declaredConstructors.filter {
            it.parameterTypes.firstOrNull() == Boolean::class.javaPrimitiveType
        }.forEach { ctor ->
            XposedBridge.hookMethod(ctor, object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    if (param.args.isNotEmpty() && param.args[0] is Boolean) {
                        param.args[0] = false
                    }
                }
            })
        }
    }
    runCatching {
        LineHomeModuleFilter.registerFilter(classLoader, ::lineHomePageDataClass.clazz) { type ->
            type == "HomeTabLypRecommendation"
        }
    }
}
