package io.github.nexalloy.morphe.telegram.ads

import io.github.nexalloy.morphe.Fingerprint
import io.github.nexalloy.morphe.Opcode
import io.github.nexalloy.morphe.findClassDirect
import io.github.nexalloy.morphe.findFieldDirect
import io.github.nexalloy.morphe.findMethodDirect
import io.github.nexalloy.morphe.findMethodListDirect
import io.github.nexalloy.morphe.literal
import io.github.nexalloy.morphe.newInstance
import io.github.nexalloy.morphe.opcodeEnum
import io.github.nexalloy.morphe.strings
import org.luckypray.dexkit.result.MethodData
import java.lang.reflect.Modifier

internal const val GET_SPONSORED_MESSAGES = "Lorg/telegram/tgnet/TLRPC\$TL_messages_getSponsoredMessages;"
internal const val GET_SPONSORED_PEERS = "Lorg/telegram/tgnet/TLRPC\$TL_contacts_getSponsoredPeers;"
internal const val TLRPC_DIALOG = "Lorg/telegram/tgnet/TLRPC\$Dialog;"
internal const val TLRPC_CHAT = "Lorg/telegram/tgnet/TLRPC\$Chat;"

private const val GET_SPONSORED_MESSAGES_CLASS = "org.telegram.tgnet.TLRPC\$TL_messages_getSponsoredMessages"
private const val TLRPC_DIALOG_CLASS = "org.telegram.tgnet.TLRPC\$Dialog"
private const val TLRPC_CHAT_CLASS = "org.telegram.tgnet.TLRPC\$Chat"

/**
 * MessagesController.getSponsoredMessages(long) — resolved by parameter shape + TL_messages_getSponsoredMessages
 * construction so R8-obfuscated Telegram builds (13.2+ / 13.4.6+) match seamlessly.
 */
val getSponsoredMessagesMethod = findMethodDirect {
    findMethod {
        matcher {
            paramTypes("long")
            addInvoke {
                declaredClass(GET_SPONSORED_MESSAGES_CLASS)
                name = "<init>"
            }
        }
    }.single { m ->
        !Modifier.isStatic(m.modifiers) &&
            m.returnTypeName != "void" &&
            m.returnTypeName != "boolean"
    }
}

/**
 * VideoAds.load()
 */
internal object VideoAdsLoadFingerprint : Fingerprint(
    definingClass = "Lorg/telegram/messenger/video/VideoAds;",
    returnType = "V",
    parameters = listOf(),
    filters = listOf(newInstance(GET_SPONSORED_MESSAGES))
)

/**
 * Global search's (int, String)V query method constructing TL_contacts_getSponsoredPeers.
 */
internal object SearchSponsoredPeersFingerprint : Fingerprint(
    returnType = "V",
    parameters = listOf("I", "Ljava/lang/String;"),
    filters = listOf(newInstance(GET_SPONSORED_PEERS))
)

/**
 * Resolved MessagesController class (un-obfuscated or R8-obfuscated e.g. Lx87;).
 */
val messagesControllerClass = findClassDirect {
    getSponsoredMessagesMethod().declaredClass!!
}

private fun org.luckypray.dexkit.DexKitBridge.findSortDialogsWithIndices(): Pair<MethodData, Int> {
    val controllerName = messagesControllerClass().name
    val candidates = findMethod {
        matcher {
            declaredClass(controllerName)
            returnType = "void"
            paramCount = 1
            addInvoke {
                declaredClass("java.util.ArrayList")
                name = "add"
                paramTypes("int", "java.lang.Object")
            }
        }
    }.filter { m ->
        !Modifier.isStatic(m.modifiers) && m.paramTypeNames.firstOrNull()?.startsWith("java.") == false
    }

    for (method in candidates) {
        val code = method.instructions.toList()
        for (add in 6 until code.size - 2) {
            val call = code[add].methodRef ?: continue
            if (call.declaredClassName != "java.util.ArrayList" ||
                call.name != "add" ||
                call.paramTypeNames != listOf("int", "java.lang.Object")
            ) {
                continue
            }
            val promoRead = code[add - 6]
            val leftRead = code[add - 4]
            val listRead = code[add - 2]
            val promoReRead = code[add + 2]
            if (promoRead.opcodeEnum == Opcode.IGET_OBJECT &&
                promoRead.fieldRef?.declaredClassName == controllerName &&
                promoRead.fieldRef?.typeName == TLRPC_DIALOG_CLASS &&
                code[add - 5].opcodeEnum == Opcode.IF_EQZ &&
                leftRead.opcodeEnum == Opcode.IGET_BOOLEAN &&
                leftRead.fieldRef?.declaredClassName == controllerName &&
                code[add - 3].opcodeEnum == Opcode.IF_EQZ &&
                listRead.opcodeEnum == Opcode.IGET_OBJECT &&
                listRead.fieldRef?.typeName == "java.util.ArrayList" &&
                code[add - 1].literal == 0L &&
                code[add + 1].literal == -2L &&
                promoReRead.opcodeEnum == Opcode.IGET_OBJECT &&
                promoReRead.fieldRef?.descriptor == promoRead.fieldRef?.descriptor
            ) {
                return method to add
            }
        }
    }
    error("sortDialogs cached proxy reinsertion pattern not found in $controllerName")
}

/**
 * MessagesController.sortDialogs(...) method handling promoDialog and isLeftPromoChannel reinsertion.
 */
val sortDialogsMethod = findMethodDirect {
    findSortDialogsWithIndices().first
}

/**
 * MessagesController.promoDialog field.
 */
val promoDialogField = findFieldDirect {
    val (sort, add) = findSortDialogsWithIndices()
    sort.instructions[add - 6].fieldRef!!
}

/**
 * MessagesController.isLeftPromoChannel boolean field.
 */
val isLeftPromoChannelField = findFieldDirect {
    val (sort, add) = findSortDialogsWithIndices()
    sort.instructions[add - 4].fieldRef!!
}

/**
 * MessagesController.promoDialogType int field (resolved via "promoDialogType" or "proxy_secret").
 */
val promoDialogTypeField = findFieldDirect {
    val controller = messagesControllerClass()
    val named = controller.fields.firstOrNull { it.name == "promoDialogType" && it.typeName == "int" }
    if (named != null) return@findFieldDirect named

    val proxyCheck = findMethod {
        matcher {
            declaredClass(controller.name)
            strings("proxy_secret")
        }
    }.first()
    val code = proxyCheck.instructions.toList()
    for (i in 0 until code.size - 3) {
        val read = code[i]
        if (read.opcodeEnum != Opcode.IGET) continue
        val fieldRef = read.fieldRef ?: continue
        if (fieldRef.declaredClassName != controller.name || fieldRef.typeName != "int") continue
        val next = code[i + 1].opcodeEnum
        val strRead = when {
            next == Opcode.IF_NEZ -> code.getOrNull(i + 2)
            code.getOrNull(i + 2)?.opcodeEnum == Opcode.IF_NE -> code.getOrNull(i + 3)
            else -> null
        }
        if (strRead?.opcodeEnum == Opcode.IGET_OBJECT &&
            strRead.fieldRef?.declaredClassName == controller.name &&
            strRead.fieldRef?.typeName == "java.lang.String"
        ) {
            return@findFieldDirect fieldRef
        }
    }
    error("promoDialogType field not found in ${controller.name}")
}

/**
 * MessagesController.getChat(Long) method.
 */
val getChatMethod = findMethodDirect {
    val controller = messagesControllerClass()
    controller.methods.firstOrNull { m ->
        !Modifier.isStatic(m.modifiers) &&
            m.name == "getChat" &&
            m.paramTypeNames == listOf("java.lang.Long") &&
            m.returnTypeName == TLRPC_CHAT_CLASS
    } ?: controller.methods.single { m ->
        !Modifier.isStatic(m.modifiers) &&
            m.paramTypeNames == listOf("java.lang.Long") &&
            m.returnTypeName == TLRPC_CHAT_CLASS
    }
}

/**
 * DialogFilter.includesDialog(AccountInstance, long, TLRPC$Dialog[, boolean]) methods.
 */
val dialogFilterIncludesMethods = findMethodListDirect {
    val sort = sortDialogsMethod()
    val includeRef = sort.invokes.first { ref ->
        ref.returnTypeName == "boolean" &&
            ref.paramTypeNames.size in 3..4 &&
            ref.paramTypeNames[1] == "long" &&
            ref.paramTypeNames[2] == TLRPC_DIALOG_CLASS &&
            (ref.paramTypeNames.size == 3 || ref.paramTypeNames[3] == "boolean")
    }
    findMethod {
        matcher {
            declaredClass(includeRef.declaredClassName)
            name = includeRef.name
            returnType = "boolean"
        }
    }.filter { m ->
        !Modifier.isStatic(m.modifiers) &&
            m.paramTypeNames.size in 3..4 &&
            m.paramTypeNames[0] == includeRef.paramTypeNames[0] &&
            m.paramTypeNames[1] == "long" &&
            m.paramTypeNames[2] == TLRPC_DIALOG_CLASS &&
            (m.paramTypeNames.size == 3 || m.paramTypeNames[3] == "boolean")
    }
}

/**
 * AccountInstance.getMessagesController() method (returns resolved MessagesController class).
 */
val accountGetMessagesControllerMethod = findMethodDirect {
    val controller = messagesControllerClass()
    val accountClass = dialogFilterIncludesMethods().first().paramTypeNames[0]
    findMethod {
        matcher {
            declaredClass(accountClass)
            returnType = controller.name
            paramCount = 0
        }
    }.first { !Modifier.isStatic(it.modifiers) }
}
