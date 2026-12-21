package io.github.nexalloy.morphe.line.misc

import app.morphe.extension.shared.Logger
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import io.github.nexalloy.morphe.Opcode
import io.github.nexalloy.morphe.findMethodDirect
import io.github.nexalloy.morphe.findMethodListDirect
import io.github.nexalloy.morphe.line.shared.findServerFlagAccessor
import io.github.nexalloy.morphe.opcodeEnum
import io.github.nexalloy.morphe.strings
import io.github.nexalloy.patch
import io.github.nexalloy.scopedHook

val lineSearchBarAiFlagMethod = findMethodDirect {
    findServerFlagAccessor("function.search.line_ai_entry.enabled")!!
}

val lineAiFriendsFlagMethod = findMethodDirect {
    findServerFlagAccessor("function.ai.character.display_button")!!
}

val lineAiImageEditListGetterMethod = findMethodDirect {
    val parser = findMethod {
        matcher {
            strings("function.ai.lineai.enabled_entry_points")
        }
    }.first { m ->
        m.invokes.any { it.declaredClassName == "java.util.Map" && it.name == "get" } &&
            m.invokes.any { it.returnTypeName == "java.util.List" && it.paramTypeNames.isEmpty() }
    }
    val getterRef = parser.invokes.first { it.returnTypeName == "java.util.List" && it.paramTypeNames.isEmpty() }
    findMethod {
        matcher {
            declaredClass(getterRef.declaredClassName)
            name = getterRef.name
            returnType = "java.util.List"
            paramCount = 0
        }
    }.single()
}

val lineAgentIInChatHiddenUntilMethods = findMethodListDirect {
    val keyName = "CHATROOM_AI_BUTTON_SHOWN_AFTER_MILLIS"
    findMethod {
        matcher {
            paramCount = 0
            addUsingField { name = keyName }
        }
    }.filter { m ->
        m.returnTypeName == "long" || m.returnTypeName == "java.lang.Object"
    }
}

val lineWalletAgentIButtonMethod = findMethodDirect {
    findMethod {
        matcher {
            declaredClass("com.linecorp.line.wallet.impl.v3.view.WalletV3GrandDesignHeaderView")
            returnType = "void"
            paramCount = 0
            strings("onAgentIButtonClick()V")
        }
    }.single()
}

val lineCommunityButtonInitMethod = findMethodDirect {
    findMethod {
        matcher {
            name = "<init>"
            returnType = "void"
            addUsingField { name = "OPEN_CHAT" }
            addInvoke { name = "add"; returnType = "boolean"; paramTypes("java.lang.Object") }
        }
    }.single()
}

/**
 * Legacy Chats-tab header (sub-device) OpenChat button setup holding "onOpenChatHeaderButtonClicked()V".
 */
val lineLegacyHeaderCommunityMethod = findMethodDirect {
    findMethod {
        matcher {
            strings("onOpenChatHeaderButtonClicked()V")
        }
    }.single()
}

/**
 * Visibility boolean field read right before "onOpenChatHeaderButtonClicked()V" on sub-devices.
 */
val lineLegacyHeaderCommunityField = io.github.nexalloy.morphe.findFieldDirect {
    val m = lineLegacyHeaderCommunityMethod()
    val code = m.instructions.toList()
    val nameIdx = code.indexOfFirst { it.string == "onOpenChatHeaderButtonClicked()V" }
    require(nameIdx > 0) { "onOpenChatHeaderButtonClicked()V not found" }
    (nameIdx - 1 downTo 0).firstNotNullOf { i ->
        if (code[i].opcodeEnum == Opcode.IGET_BOOLEAN) code[i].fieldRef else null
    }
}

val lineAttachMenuServiceGateMethod = findMethodDirect {
    findMethod {
        matcher {
            returnType = "boolean"
            addInvoke { declaredClass("java.lang.Object"); name = "getClass" }
            addUsingField { type("java.util.Set") }
            addInvoke { declaredClass("java.util.Set"); name = "contains" }
        }
    }.first { m ->
        val code = m.instructions.toList()
        val hasGetClassBool = (0 until code.lastIndex).any { i ->
            code[i].methodRef?.name == "getClass" && code[i + 1].opcodeEnum == Opcode.IGET_BOOLEAN
        }
        val hasSetContains = (0 until code.lastIndex).any { i ->
            code[i].opcodeEnum == Opcode.IGET_OBJECT &&
                code[i].fieldRef?.typeName == "java.util.Set" &&
                code[i + 1].methodRef?.let { it.declaredClassName == "java.util.Set" && it.name == "contains" } == true
        }
        hasGetClassBool && hasSetContains
    }
}

val lineServiceBadgeVisibleMethod = findMethodDirect {
    val clinit = findMethod {
        matcher {
            name = "<clinit>"
            returnType = "void"
            addUsingField { name = "NEW" }
            addUsingField { name = "UPDATE" }
            addUsingField { name = "EVENT" }
            addUsingField { name = "EXPIRED" }
        }
    }.single()
    findMethod {
        matcher {
            declaredClass(clinit.declaredClassName)
            returnType = "boolean"
            paramCount = 0
            addUsingField { name = "isVisible" }
        }
    }.single()
}

val lineAttachButtonDotMethod = findMethodDirect {
    findMethod {
        matcher {
            returnType = "boolean"
            paramCount = 0
            addUsingField { name = "PLUS_MENU" }
            addUsingField { name = "DOT" }
        }
    }.single()
}

val lineOpenUriIntentBuilderMethod = findMethodDirect {
    findMethod {
        matcher {
            declaredClass("com.linecorp.browser.OpenUriActivity\$b")
            returnType = "android.content.Intent"
            paramCount = 8
        }
    }.single { m ->
        m.paramTypeNames.contains("com.linecorp.browser.OpenUriActivity\$a")
    }
}

val lineHeaderButtonShowDotMethod = findMethodDirect {
    findMethod {
        matcher {
            declaredClass("jp.naver.line.android.common.view.header.HeaderButton")
            returnType = "void"
            paramTypes("int", "boolean")
        }
    }.single()
}

val lineSettingTextNewBadgeMethod = findMethodDirect {
    findMethod {
        matcher {
            declaredClass("com.linecorp.line.settings.base.itemview.LineUserSettingTextItemView")
            name = "setNewBadgeVisible"
            returnType = "void"
            paramTypes("boolean")
        }
    }.single()
}

val lineSettingSwitchNewMarkMethod = findMethodDirect {
    findMethod {
        matcher {
            declaredClass("com.linecorp.line.settings.base.itemview.LineUserSettingSwitchItemView")
            name = "setIsNewMarkVisible"
            returnType = "void"
            paramTypes("boolean")
        }
    }.single()
}

val HideLineAgentIButtons = patch(
    name = "Hide LINE Agent i buttons",
    description = "Hides Agent i from the search bar, Wallet header, and keeps Agent i hidden in chats.",
    use = false
) {
    runCatching {
        ::lineSearchBarAiFlagMethod.hookMethod(object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                param.result = false
            }
        })
    }
    runCatching {
        ::lineAgentIInChatHiddenUntilMethods.dexMethodList.forEach { m ->
            runCatching {
                XposedBridge.hookMethod(m.toMethod(), object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        param.result = if (m.returnTypeName == "long") Long.MAX_VALUE else java.lang.Long.valueOf(Long.MAX_VALUE)
                    }
                })
            }
        }
    }
    runCatching {
        ::lineWalletAgentIButtonMethod.hookMethod(object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                param.result = null
            }
        })
    }
}

val HideLineAiFriendsButton = patch(
    name = "Hide LINE AI Friends button",
    description = "Removes the AI Friends button from the Chats tab header and restores the Album button.",
    use = false
) {
    runCatching {
        ::lineAiFriendsFlagMethod.hookMethod(object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                param.result = false
            }
        })
    }
}

val HideLineAiImageEdit = patch(
    name = "Hide LINE AI image editing",
    description = "Removes AI Edit buttons from message menus and image viewers.",
    use = false
) {
    runCatching {
        ::lineAiImageEditListGetterMethod.hookMethod(object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                param.result = emptyList<Any>()
            }
        })
    }
}

val HideLineCommunityButton = patch(
    name = "Hide LINE OpenChat header button",
    description = "Removes the OpenChat (Community) button from the Chats tab header.",
    use = false
) {
    runCatching {
        val addMethod = MutableList::class.java.getMethod("add", Any::class.java)
        ::lineCommunityButtonInitMethod.hookMethod(
            scopedHook(addMethod) {
                before { param ->
                    val arg = param.args.getOrNull(0) as? Enum<*>
                    if (arg?.name == "OPEN_CHAT") {
                        param.result = false
                    }
                }
            }
        )
    }
    // Older sub-device Chats header (ViewModel boolean read right before "onOpenChatHeaderButtonClicked()V")
    runCatching {
        val visField = ::lineLegacyHeaderCommunityField.field.apply { isAccessible = true }
        ::lineLegacyHeaderCommunityMethod.hookMethod(object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                val target = listOfNotNull(param.thisObject, *(param.args ?: emptyArray()))
                    .firstOrNull { visField.declaringClass.isInstance(it) } ?: return
                runCatching { visField.setBoolean(target, false) }
            }
        })
    }
}

val HideLineAttachMenuExtraTools = patch(
    name = "Hide LINE attach menu extra tools",
    description = "Removes server-provided tools (Poll, Schedule, etc.) from the chat '+' attach menu.",
    use = false
) {
    runCatching {
        ::lineAttachMenuServiceGateMethod.hookMethod(object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                param.result = false
            }
        })
    }
}

val HideLineNewItemBadges = patch(
    name = "Hide LINE new item badges",
    description = "Hides green dots and 'N' badges across headers, settings, services, and '+' button.",
    use = false
) {
    runCatching {
        ::lineHeaderButtonShowDotMethod.hookMethod(object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                param.result = null
            }
        })
    }
    runCatching {
        ::lineSettingTextNewBadgeMethod.hookMethod(object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                param.args[0] = false
            }
        })
    }
    runCatching {
        ::lineSettingSwitchNewMarkMethod.hookMethod(object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                param.args[0] = false
            }
        })
    }
    runCatching {
        ::lineServiceBadgeVisibleMethod.hookMethod(object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                param.result = false
            }
        })
    }
    runCatching {
        ::lineAttachButtonDotMethod.hookMethod(object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                param.result = false
            }
        })
    }
}

val OpenLineLinksInExternalBrowser = patch(
    name = "Open LINE links in external browser",
    description = "Opens web URLs in your default browser instead of LINE's in-app browser (LIFF stays in LINE).",
    use = false
) {
    runCatching {
        val modeEnumClass = classLoader.loadClass("com.linecorp.browser.OpenUriActivity\$a")
        @Suppress("UNCHECKED_CAST")
        val externalMode = modeEnumClass.enumConstants?.firstOrNull {
            (it as? Enum<*>)?.name == "EXTERNAL_WITHOUT_CUSTOMTABS"
        } ?: return@runCatching

        ::lineOpenUriIntentBuilderMethod.hookMethod(object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                val args = param.args ?: return
                val modeIndex = args.indexOfFirst { modeEnumClass.isInstance(it) }.takeIf { it >= 0 }
                    ?: (param.method as? java.lang.reflect.Method)?.parameterTypes?.indexOfFirst { it == modeEnumClass }
                    ?: -1
                if (modeIndex in args.indices) {
                    args[modeIndex] = externalMode
                    Logger.printDebug { "LINE ExternalBrowser: Forced EXTERNAL_WITHOUT_CUSTOMTABS" }
                }
            }
        })
    }
}
