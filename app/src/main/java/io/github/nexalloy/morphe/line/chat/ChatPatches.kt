package io.github.nexalloy.morphe.line.chat

import app.morphe.extension.shared.Logger
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import io.github.nexalloy.morphe.Opcode
import io.github.nexalloy.morphe.findMethodDirect
import io.github.nexalloy.morphe.opcodeEnum
import io.github.nexalloy.morphe.strings
import io.github.nexalloy.patch
import io.github.nexalloy.scopedHook

val lineUnsentMessageDbWriteMethod = findMethodDirect {
    findMethod {
        matcher {
            returnType = "java.lang.Object"
            paramTypes("java.lang.Object")
            strings("reactions", "server_message_id=?", "multiple_image_message_mapping", "local_message_id = ?")
        }
    }.single()
}

val lineUnsentGuardCheckMethod = findMethodDirect {
    val dbWrite = findMethod {
        matcher {
            returnType = "java.lang.Object"
            paramTypes("java.lang.Object")
            strings("reactions", "server_message_id=?", "multiple_image_message_mapping", "local_message_id = ?")
        }
    }.single()

    dbWrite.invokes.firstOrNull { ref ->
        ref.name == "isUnsentMessage" && ref.returnTypeName == "boolean" && ref.paramTypeNames.isEmpty()
    } ?: run {
        val code = dbWrite.instructions.toList()
        (0 until code.size - 2).firstNotNullOf { i ->
            if (code[i].opcodeEnum != Opcode.INVOKE_VIRTUAL) return@firstNotNullOf null
            val ref = code[i].methodRef ?: return@firstNotNullOf null
            val branch = code[i + 2].opcodeEnum
            val matchesBranch = branch == Opcode.IF_NEZ || (
                branch == Opcode.IF_EQZ && i + 3 < code.size && (
                    code[i + 3].opcodeEnum == Opcode.GOTO ||
                        code[i + 3].opcodeEnum == Opcode.GOTO_16 ||
                        code[i + 3].opcodeEnum == Opcode.GOTO_32
                    )
                )
            if (ref.returnTypeName == "boolean" &&
                ref.paramTypeNames.isEmpty() &&
                code[i + 1].opcodeEnum == Opcode.MOVE_RESULT &&
                matchesBranch
            ) {
                ref
            } else {
                null
            }
        }
    }
}

val lineReadManagerOpenWrapperMethod = findMethodDirect {
    val worker = findMethod {
        matcher {
            returnType = "void"
            paramTypes("long", "java.lang.String", "boolean")
            addInvoke {
                declaredClass("jp.naver.line.android.thrift.client.TalkServiceClient")
                returnType = "void"
                paramTypes("int", "java.lang.String", "java.lang.String")
            }
        }
    }.single()

    findMethod {
        matcher {
            declaredClass(worker.declaredClassName)
            returnType = "void"
            paramTypes("java.lang.String", "java.lang.String")
        }
    }.single()
}

val KeepLineUnsentMessages = patch(
    name = "Keep unsent LINE messages",
    description = "Prevents LINE from deleting or wiping messages unsent by others in 1:1 and group chats.",
    use = false
) {
    runCatching {
        val guardMethod = ::lineUnsentGuardCheckMethod.method
        ::lineUnsentMessageDbWriteMethod.hookMethod(
            scopedHook(guardMethod) {
                before { param ->
                    Logger.printDebug { "LINE KeepUnsentMessages: Bypassed unsend DB overwrite" }
                    param.result = true
                }
            }
        )
    }
}

val KeepLineChatsUnread = patch(
    name = "Keep LINE chats unread",
    description = "Prevents opening a chat from marking it read or sending a read receipt. Manual 'Mark as read' still works.",
    use = false
) {
    runCatching {
        ::lineReadManagerOpenWrapperMethod.hookMethod(object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                Logger.printDebug { "LINE KeepChatsUnread: Suppressed auto-read on chat open" }
                param.result = null
            }
        })
    }
}
