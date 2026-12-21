package io.github.nexalloy.morphe.facebook.ads

import app.morphe.extension.shared.Logger
import de.robv.android.xposed.XC_MethodHook
import io.github.nexalloy.morphe.facebook.settings.FacebookSettings
import io.github.nexalloy.morphe.findMethodDirect
import io.github.nexalloy.morphe.strings
import io.github.nexalloy.patch
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.Optional
import java.util.concurrent.ConcurrentHashMap

private const val SPONSORED_TEST_KEY = "sponsored_timeline_stories_test_key"
private const val ORGANIC_TEST_KEY = "timeline_stories_test_key"
private const val COMPONENT_NAME = "TimelineStoryComponent"
private const val COMPONENT_LOG_NAME = "timeline_story_component"
private const val GRAPHQL_STORY_CLASS = "com.facebook.graphql.model.GraphQLStory"

/**
 * Matches TimelineStoryComponent render method (holds TimelineStoryComponent <=589, or timeline_story_component in 590+).
 */
val timelineStoryRenderMethod = findMethodDirect {
    findMethod {
        matcher {
            strings(SPONSORED_TEST_KEY, ORGANIC_TEST_KEY)
        }
    }.first { m ->
        !Modifier.isStatic(m.modifiers) &&
            !m.returnTypeName.let { it == "void" || it == "boolean" || it == "int" } &&
            m.instructions.any { it.string == COMPONENT_NAME || it.string == COMPONENT_LOG_NAME }
    }
}

val HideSponsoredProfilePosts = patch(
    name = "Hide sponsored profile posts",
    description = "Removes the ads between the posts on someone's profile or a Page.",
) {
    val storyClass by lazy(LazyThreadSafetyMode.PUBLICATION) {
        runCatching { classLoader.loadClass(GRAPHQL_STORY_CLASS) }.getOrNull()
    }
    val storyInterfaces by lazy(LazyThreadSafetyMode.PUBLICATION) {
        val sc = storyClass ?: return@lazy emptySet<Class<*>>()
        val ifaces = mutableSetOf<Class<*>>()
        var curr: Class<*>? = sc
        while (curr != null) {
            ifaces.addAll(curr.interfaces)
            curr = curr.superclass
        }
        ifaces.toSet()
    }
    val sponsoredDataAccessor: Method? by lazy(LazyThreadSafetyMode.PUBLICATION) {
        storyClass?.declaredMethods?.firstOrNull { m ->
            m.parameterTypes.isEmpty() && (m.returnType.name.endsWith("SponsoredData") || m.returnType.simpleName == "GraphQLSponsoredData")
        }?.apply { isAccessible = true }
    }
    val unitFieldCache = ConcurrentHashMap<Class<*>, Optional<Field>>()

    runCatching {
        ::timelineStoryRenderMethod.hookMethod(object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                if (!FacebookSettings.isEnabled(FacebookSettings.KEY_HIDE_SPONSORED_PROFILE_POSTS)) return

                val componentInstance = param.thisObject ?: return
                val ifaces = storyInterfaces
                if (ifaces.isEmpty()) return

                val field = unitFieldCache.computeIfAbsent(componentInstance.javaClass) { clazz ->
                    val found = clazz.declaredFields.firstOrNull { f ->
                        ifaces.any { iface -> iface.isAssignableFrom(f.type) }
                    }?.apply { isAccessible = true }
                    Optional.ofNullable(found)
                }.orElse(null) ?: return
                val unit = field.get(componentInstance) ?: return

                if (GRAPHQL_STORY_CLASS == unit.javaClass.name || unit.javaClass.superclass?.name == GRAPHQL_STORY_CLASS) {
                    val sponsoredData = runCatching {
                        sponsoredDataAccessor?.invoke(unit)
                    }.getOrNull()

                    if (sponsoredData != null) {
                        Logger.printDebug { "HideSponsoredProfilePosts: Blocked sponsored profile post" }
                        param.result = null
                    }
                }
            }
        })
    }
}
