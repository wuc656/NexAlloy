package io.github.nexalloy.morphe.line.shared

import app.morphe.extension.shared.Logger
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import io.github.nexalloy.morphe.Opcode
import io.github.nexalloy.morphe.findClassDirect
import io.github.nexalloy.morphe.opcodeEnum
import io.github.nexalloy.morphe.strings
import org.luckypray.dexkit.DexKitBridge
import org.luckypray.dexkit.result.MethodData
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.Collections
import java.util.WeakHashMap

/**
 * Resolves the `() -> boolean` accessor invoked right after `const-string "<key>"` in server flag parsing.
 */
fun DexKitBridge.findServerFlagAccessor(key: String): MethodData? {
    val methods = findMethod {
        matcher {
            strings(key)
        }
    }
    return methods.firstNotNullOfOrNull { method ->
        val code = method.instructions.toList()
        var found: MethodData? = null
        for (i in 0 until code.lastIndex) {
            if (code[i].string == key) {
                val next = code[i + 1].methodRef
                if (next != null && next.returnTypeName == "boolean" && next.paramTypeNames.isEmpty()) {
                    found = next
                    break
                }
            }
        }
        found
    }
}

val lineHomePageDataClass = findClassDirect {
    findMethod {
        matcher {
            name = "toString"
            returnType = "java.lang.String"
            strings("PageData(modules=")
        }
    }.single().let { m ->
        findClass { matcher { className(m.declaredClassName) } }.single()
    }
}

object LineHomeModuleFilter {
    private val predicates = Collections.synchronizedList(mutableListOf<(String) -> Boolean>())
    private val hookedClasses = Collections.synchronizedSet(mutableSetOf<Class<*>>())

    @Volatile
    private var cachedModuleField: Field? = null

    @Volatile
    private var cachedGetTypeMethod: Method? = null

    fun registerFilter(
        classLoader: ClassLoader,
        pageDataClass: Class<*>,
        shouldHide: (String) -> Boolean,
    ) {
        predicates.add(shouldHide)
        if (!hookedClasses.add(pageDataClass)) return

        val ctors = pageDataClass.declaredConstructors.filter { ctor ->
            ctor.parameterTypes.firstOrNull() == List::class.java
        }
        ctors.forEach { ctor ->
            XposedBridge.hookMethod(ctor, object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    val list = param.args.getOrNull(0) as? List<*> ?: return
                    if (list.isEmpty() || predicates.isEmpty()) return
                    val filtered = filterList(list) ?: return
                    param.args[0] = filtered
                }
            })
        }
    }

    private fun filterList(list: List<*>): List<Any?>? {
        var changed = false
        val kept = ArrayList<Any?>(list.size)
        for (elem in list) {
            val type = elem?.let { extractType(it) }
            if (type != null && predicates.any { it(type) }) {
                changed = true
                Logger.printDebug { "LineHomeModuleFilter: Hid Home module '$type'" }
            } else {
                kept.add(elem)
            }
        }
        return if (changed) kept else null
    }

    private fun extractType(elem: Any): String? = runCatching {
        val modField = cachedModuleField?.takeIf { it.declaringClass.isInstance(elem) } ?: run {
            elem.javaClass.declaredFields.firstOrNull { f ->
                !Modifier.isStatic(f.modifiers) && f.type.methods.any { m ->
                    m.name == "getType" && m.returnType == String::class.java && m.parameterTypes.isEmpty()
                }
            }?.apply { isAccessible = true }?.also { cachedModuleField = it }
        } ?: return null
        val mod = modField.get(elem) ?: return null
        val getType = cachedGetTypeMethod?.takeIf { it.declaringClass.isInstance(mod) } ?: run {
            mod.javaClass.getMethod("getType").also { cachedGetTypeMethod = it }
        }
        getType.invoke(mod) as? String
    }.getOrNull()
}
