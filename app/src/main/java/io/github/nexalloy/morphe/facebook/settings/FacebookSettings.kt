package io.github.nexalloy.morphe.facebook.settings

import android.content.Context
import android.content.SharedPreferences

object FacebookSettings {
    private const val PREF_NAME = "hushfacebook_prefs"

    // Default values matched with Hushfacebook
    const val KEY_HIDE_SPONSORED_POSTS = "hushfacebook_hide_sponsored_posts"
    const val KEY_HIDE_PROMOTED_POSTS = "hushfacebook_hide_promoted_posts"
    const val KEY_HIDE_SPONSORED_REELS = "hushfacebook_hide_sponsored_reels"
    const val KEY_HIDE_SPONSORED_STORIES = "hushfacebook_hide_sponsored_stories"
    const val KEY_HIDE_AFFILIATE_LINKS = "hushfacebook_hide_affiliate_links"
    const val KEY_BLOCK_PROMO_NOTIFS = "hushfacebook_block_promo_notifications"
    const val KEY_BLOCK_AD_TELEMETRY = "hushfacebook_block_ad_telemetry"
    const val KEY_BLOCK_AD_PREFETCH = "hushfacebook_block_ad_prefetch"
    const val KEY_DISABLE_AUDIENCE_NETWORK = "hushfacebook_disable_audience_network"
    const val KEY_HIDE_REELS_IN_FEED = "hushfacebook_hide_reels_in_feed"
    const val KEY_HIDE_SUGGESTED_POSTS = "hushfacebook_hide_suggested_posts"
    const val KEY_HIDE_SPONSORED_PROFILE_POSTS = "hushfacebook_hide_sponsored_profile_posts"
    const val KEY_HIDE_META_AI_QUESTIONS = "hushfacebook_hide_meta_ai_questions"
    const val KEY_HIDE_FEEDS_HEADER = "hushfacebook_hide_feeds_header"
    const val KEY_KEEP_POST_DATES = "hushfacebook_keep_post_dates"
    const val KEY_HIDE_SPONSORED_SEARCH_RESULTS = "hushfacebook_hide_sponsored_search_results"
    const val KEY_BOTTOM_TAB_BAR = "hushfacebook_bottom_tab_bar"
    const val KEY_HIDE_SPONSORED_MARKETPLACE = "hushfacebook_hide_sponsored_marketplace"
    const val KEY_SANITIZE_SHARING_LINKS = "hushfacebook_sanitize_sharing_links"
    const val KEY_HIDE_SUGGESTED_STORIES = "hushfacebook_hide_suggested_stories"
    const val KEY_HIDE_REEL_PROMPTS = "hushfacebook_hide_reel_prompts"
    const val KEY_DONT_SEND_REEL_WATCH_HISTORY = "hushfacebook_dont_send_reel_watch_history"
    const val KEY_VIEW_STORIES_ANONYMOUSLY = "hushfacebook_view_stories_anonymously"
    const val KEY_STOP_STORY_AUTO_ADVANCE = "hushfacebook_stop_story_auto_advance"
    const val KEY_DEFAULT_PLAYBACK_QUALITY = "hushfacebook_default_playback_quality"
    const val KEY_PLAYBACK_QUALITY = "hushfacebook_playback_quality"
    const val KEY_BLOCK_GAME_ADS = "hushfacebook_block_game_ads"
    const val KEY_BLOCK_FEED_AUTO_REFRESH = "hushfacebook_block_feed_auto_refresh"
    const val KEY_REELS_PIP = "hushfacebook_reels_pip"
    const val KEY_EXTERNAL_BROWSER = "hushfacebook_external_browser"

    // Mapping of Hushfacebook internal settings keys to NexAlloy Patch names
    val PATCH_MAPPING: Map<String, String> = mapOf(
        KEY_HIDE_SPONSORED_POSTS to "Hide sponsored and suggested posts",
        KEY_HIDE_PROMOTED_POSTS to "Hide sponsored and suggested posts",
        KEY_HIDE_SUGGESTED_POSTS to "Hide sponsored and suggested posts",
        KEY_HIDE_REELS_IN_FEED to "Hide sponsored and suggested posts",
        KEY_BLOCK_AD_PREFETCH to "Block background ad prefetch",
        KEY_DISABLE_AUDIENCE_NETWORK to "Disable Audience Network",
        KEY_HIDE_SPONSORED_STORIES to "Hide sponsored stories",
        KEY_HIDE_SPONSORED_REELS to "Hide sponsored reels",
        KEY_HIDE_AFFILIATE_LINKS to "Hide affiliate product links",
        KEY_BLOCK_PROMO_NOTIFS to "Block promotional notifications",
        KEY_BLOCK_AD_TELEMETRY to "Block ad telemetry",
        KEY_HIDE_SPONSORED_PROFILE_POSTS to "Hide sponsored profile posts",
        KEY_HIDE_META_AI_QUESTIONS to "Hide Meta AI questions under posts",
        KEY_HIDE_FEEDS_HEADER to "Hide the Feeds header",
        KEY_KEEP_POST_DATES to "Keep post dates",
        KEY_HIDE_SPONSORED_SEARCH_RESULTS to "Hide sponsored search results",
        KEY_BOTTOM_TAB_BAR to "Tab bar at the bottom",
        KEY_HIDE_SPONSORED_MARKETPLACE to "Hide sponsored Marketplace listings",
        KEY_SANITIZE_SHARING_LINKS to "Sanitize sharing links",
        KEY_HIDE_SUGGESTED_STORIES to "Hide suggested stories",
        KEY_HIDE_REEL_PROMPTS to "Hide reel interest prompts",
        KEY_DONT_SEND_REEL_WATCH_HISTORY to "Don't send reel watch history",
        KEY_VIEW_STORIES_ANONYMOUSLY to "View stories anonymously",
        KEY_STOP_STORY_AUTO_ADVANCE to "Stop Story auto-advance",
        KEY_DEFAULT_PLAYBACK_QUALITY to "Default playback quality",
        KEY_BLOCK_GAME_ADS to "Block Instant Games ads",
        KEY_BLOCK_FEED_AUTO_REFRESH to "Block feed auto refresh",
        KEY_REELS_PIP to "Reels picture-in-picture",
        KEY_EXTERNAL_BROWSER to "Open links in external browser"
    )

    private var prefs: SharedPreferences? = null
    private var remotePrefs: SharedPreferences? = null

    fun init(context: Context) {
        if (prefs == null) {
            prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        }
    }

    fun initRemote(remote: SharedPreferences?) {
        remotePrefs = remote
    }

    /**
     * Checks if the backing patch in NexAlloy is enabled.
     * If the Patch is turned off in NexAlloy, this returns false.
     */
    fun isPatchEnabledInNexAlloy(key: String): Boolean {
        val patchName = PATCH_MAPPING[key] ?: return true
        if (remotePrefs != null && remotePrefs!!.contains(patchName)) {
            return remotePrefs!!.getBoolean(patchName, true)
        }
        return true
    }

    val DEFAULT_VALUES: Map<String, Boolean> = mapOf(
        // Ads-only defaults = true
        KEY_HIDE_SPONSORED_POSTS to true,
        KEY_HIDE_PROMOTED_POSTS to true,
        KEY_HIDE_SPONSORED_PROFILE_POSTS to true,
        KEY_HIDE_AFFILIATE_LINKS to true,
        KEY_HIDE_SPONSORED_STORIES to true,
        KEY_HIDE_SPONSORED_REELS to true,
        KEY_HIDE_SPONSORED_MARKETPLACE to true,
        KEY_HIDE_SPONSORED_SEARCH_RESULTS to true,
        KEY_BLOCK_AD_PREFETCH to true,
        KEY_BLOCK_AD_TELEMETRY to true,
        KEY_DISABLE_AUDIENCE_NETWORK to true,
        KEY_BLOCK_GAME_ADS to true,
        // Non-ad features default = false
        KEY_HIDE_SUGGESTED_POSTS to false,
        KEY_HIDE_REELS_IN_FEED to false,
        KEY_HIDE_META_AI_QUESTIONS to false,
        KEY_HIDE_FEEDS_HEADER to false,
        KEY_KEEP_POST_DATES to false,
        KEY_BLOCK_FEED_AUTO_REFRESH to false,
        KEY_HIDE_SUGGESTED_STORIES to false,
        KEY_VIEW_STORIES_ANONYMOUSLY to false,
        KEY_STOP_STORY_AUTO_ADVANCE to false,
        KEY_HIDE_REEL_PROMPTS to false,
        KEY_DONT_SEND_REEL_WATCH_HISTORY to false,
        KEY_REELS_PIP to false,
        KEY_DEFAULT_PLAYBACK_QUALITY to false,
        KEY_BLOCK_PROMO_NOTIFS to false,
        KEY_BOTTOM_TAB_BAR to false,
        KEY_SANITIZE_SHARING_LINKS to false,
        KEY_EXTERNAL_BROWSER to false
    )

    fun defaultFor(key: String): Boolean = DEFAULT_VALUES[key] ?: false

    fun isEnabled(key: String): Boolean {
        // If NexAlloy has disabled this patch entirely, it is disabled.
        if (!isPatchEnabledInNexAlloy(key)) {
            return false
        }
        val default = defaultFor(key)
        return prefs?.getBoolean(key, default) ?: default
    }

    fun setEnabled(key: String, value: Boolean) {
        prefs?.edit()?.putBoolean(key, value)?.apply()
    }

    fun getString(key: String, default: String): String {
        return prefs?.getString(key, default) ?: default
    }

    fun setString(key: String, value: String) {
        prefs?.edit()?.putString(key, value)?.apply()
    }

    fun resetToDefaults() {
        prefs?.edit()?.clear()?.apply()
    }
}
