package io.github.nexalloy.morphe.facebook.ads

import app.morphe.extension.shared.Logger
import io.github.nexalloy.patch
import java.lang.reflect.Method

private val SUGGESTED_UNITS = setOf(
    "GraphQLPagesYouMayLikeFeedUnit",
    "GraphQLPaginatedPagesYouMayLikeFeedUnit",
    "GraphQLCreativePagesYouMayLikeFeedUnit",
    "GraphQLPYMLWithLargeImageFeedUnit",
    "GraphQLPagesYouMayFollowFeedUnit",
    "GraphQLPagesYouMayAdvertiseFeedUnit",
    "GraphQLPymgfFeedUnit",
    "GraphQLQuickPromotionFeedUnit",
    "GraphQLQuickPromotionNativeTemplateFeedUnit",
    "GraphQLEndOfFeedUpsellCustomNTFeedUnit",
    "GraphQLExploreFeedUpsellNTUnit",
    "GraphQLGreetingCardPromotionFeedUnit",
    "GraphQLStoryGallerySurveyFeedUnit",
    "GraphQLBusinessPageReviewFeedUnit",
    "GraphQLHoldoutAdFeedUnit"
)

private val SUGGESTED_TYPE_NAMES = setOf(
    "PaginatedPeopleYouMayKnowFeedUnit",
    "GroupsYouShouldJoinFeedUnit",
    "DiscoverFeedUnit",
    "ShowreelNativeFeedUnit",
    "ShortFormVideoAttachmentFeedUnit"
)

val HideSponsoredPosts = patch(
    name = "Hide sponsored and suggested posts",
    description = "Removes sponsored, promoted, and suggested posts from the news feed.",
) {
    val edgeClass = runCatching { classLoader.loadClass(FEED_UNIT_EDGE_CLASS) }.getOrNull()
    val categoryClass = runCatching { classLoader.loadClass(FEED_STORY_CATEGORY_CLASS) }.getOrNull()
    val categoryGetter: Method? = edgeClass?.declaredMethods?.firstOrNull {
        it.returnType == categoryClass && it.parameterTypes.isEmpty()
    }?.apply { isAccessible = true }

    var cachedFeedUnitGetter: Method? = null

    fun isSuggestedUnit(obj: Any?): Boolean {
        if (obj == null) return false
        val simpleName = obj.javaClass.simpleName
        if (simpleName in SUGGESTED_UNITS) {
            return io.github.nexalloy.morphe.facebook.settings.FacebookSettings.isEnabled(
                io.github.nexalloy.morphe.facebook.settings.FacebookSettings.KEY_HIDE_SUGGESTED_POSTS, true
            )
        }
        
        val typeNameMethod = runCatching { obj.javaClass.getMethod("getTypeName") }.getOrNull()
        if (typeNameMethod != null) {
            val typeName = runCatching { typeNameMethod.invoke(obj) as? String }.getOrNull()
            if (typeName in SUGGESTED_TYPE_NAMES) {
                if (typeName == "ShowreelNativeFeedUnit" || typeName == "ShortFormVideoAttachmentFeedUnit") {
                    return io.github.nexalloy.morphe.facebook.settings.FacebookSettings.isEnabled(
                        io.github.nexalloy.morphe.facebook.settings.FacebookSettings.KEY_HIDE_REELS_IN_FEED, true
                    )
                }
                return io.github.nexalloy.morphe.facebook.settings.FacebookSettings.isEnabled(
                    io.github.nexalloy.morphe.facebook.settings.FacebookSettings.KEY_HIDE_SUGGESTED_POSTS, true
                )
            }
        }
        return false
    }

    fun isAd(edge: Any?): Boolean {
        if (edge == null || (edgeClass != null && !edgeClass.isInstance(edge))) return false
        val category = runCatching { categoryGetter?.invoke(edge) as? Enum<*> }.getOrNull()
        when (category?.name) {
            "SPONSORED" -> return io.github.nexalloy.morphe.facebook.settings.FacebookSettings.isEnabled(
                io.github.nexalloy.morphe.facebook.settings.FacebookSettings.KEY_HIDE_SPONSORED_POSTS, true
            )
            "PROMOTION" -> return io.github.nexalloy.morphe.facebook.settings.FacebookSettings.isEnabled(
                io.github.nexalloy.morphe.facebook.settings.FacebookSettings.KEY_HIDE_PROMOTED_POSTS, true
            )
        }
        
        if (cachedFeedUnitGetter != null) {
            val feedUnit = runCatching { cachedFeedUnitGetter!!.invoke(edge) }.getOrNull()
            return isSuggestedUnit(feedUnit)
        }

        // Search for the feed unit getter
        for (method in edgeClass?.declaredMethods.orEmpty()) {
            if (method.parameterTypes.isNotEmpty() || method.returnType.isPrimitive || method.returnType == String::class.java) continue
            method.isAccessible = true
            val obj = runCatching { method.invoke(edge) }.getOrNull() ?: continue
            
            // Heuristic: If it has a getTypeName method, it is likely the FeedUnit
            if (runCatching { obj.javaClass.getMethod("getTypeName") }.isSuccess) {
                cachedFeedUnitGetter = method
                return isSuggestedUnit(obj)
            }
        }
        
        return false
    }

    runCatching {
        AddNewEdgeToCollectionFingerprint.hookMethod {
            before { param ->
                val edge = param.args.firstOrNull { edgeClass?.isInstance(it) == true }
                if (isAd(edge)) {
                    Logger.printDebug { "Hide sponsored or suggested feed edge" }
                    param.result = false
                }
            }
        }
    }

    fun extractEdge(task: Any): Any? {
        val cls = edgeClass ?: return null
        for (field in task.javaClass.declaredFields) {
            field.isAccessible = true
            val value = runCatching { field.get(task) }.getOrNull() ?: continue
            if (cls.isInstance(value)) return value
            val typeName = value.javaClass.name
            if (typeName.startsWith("java.") || typeName.startsWith("android.") || typeName.startsWith("kotlin.")) continue
            val zeroArgGetters = value.javaClass.declaredMethods.filter { m ->
                m.parameterTypes.isEmpty() && (m.returnType == cls || m.returnType == Any::class.java)
            }
            if (zeroArgGetters.size <= 2) {
                for (getter in zeroArgGetters) {
                    getter.isAccessible = true
                    val nested = runCatching { getter.invoke(value) }.getOrNull()
                    if (cls.isInstance(nested)) return nested
                }
            }
        }
        return null
    }

    runCatching {
        val unitInstance = runCatching {
            classLoader.loadClass("kotlin.Unit").getField("INSTANCE").get(null)
        }.getOrNull()

        EdgeSwapRunFingerprint.hookMethod {
            before { param ->
                val task = param.thisObject ?: return@before
                val edge = extractEdge(task) ?: return@before

                if (isAd(edge)) {
                    Logger.printDebug { "Block sponsored edge swap" }
                    val returnsVoid = (param.method as? Method)?.returnType == Void.TYPE
                    param.result = if (returnsVoid) null else unitInstance
                }
            }
        }
    }
}
