package io.github.nexalloy.morphe.facebook.settings

import io.github.nexalloy.morphe.facebook.media.PlaybackQuality
import android.app.Activity
import android.app.AlertDialog
import android.graphics.Color
import android.graphics.Typeface
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView

object FacebookSettingsDialog {

    data class SettingItem(
        val key: String,
        val title: String,
        val summary: String,
        val restartRequired: Boolean = false
    )

    data class Category(
        val title: String,
        val items: List<SettingItem>
    )

    private val CATEGORIES = listOf(
        Category(
            title = "News feed",
            items = listOf(
                SettingItem(
                    FacebookSettings.KEY_HIDE_SPONSORED_POSTS,
                    "Hide sponsored posts",
                    "Paid ads in the feed. They're dropped before Facebook adds them, so no gap is left."
                ),
                SettingItem(
                    FacebookSettings.KEY_HIDE_PROMOTED_POSTS,
                    "Hide promoted posts",
                    "Posts Facebook files as promotions rather than as ads."
                ),
                SettingItem(
                    FacebookSettings.KEY_HIDE_SPONSORED_PROFILE_POSTS,
                    "Hide sponsored profile posts",
                    "Ads between the posts on someone's profile or a Page. Their own posts stay."
                ),
                SettingItem(
                    FacebookSettings.KEY_HIDE_AFFILIATE_LINKS,
                    "Hide affiliate product links",
                    "The product cards of shop links creators add to posts, on reels, under feed posts and in the comments."
                ),
                SettingItem(
                    FacebookSettings.KEY_HIDE_SUGGESTED_POSTS,
                    "Hide suggested and promoted posts",
                    "Removes Pages you may like, groups, and people you may know from the feed."
                ),
                SettingItem(
                    FacebookSettings.KEY_HIDE_REELS_IN_FEED,
                    "Hide Reels in the feed",
                    "The rows of reels between posts, and the reels Facebook adds where your feed ends."
                ),
                SettingItem(
                    FacebookSettings.KEY_HIDE_META_AI_QUESTIONS,
                    "Hide Meta AI questions under posts",
                    "Removes the row of Meta AI questions Facebook puts under posts."
                ),
                SettingItem(
                    FacebookSettings.KEY_HIDE_FEEDS_HEADER,
                    "Hide the Feeds header",
                    "Removes the title row and filter pills (All, Favorites, Friends) from Feeds tab.",
                    restartRequired = true
                ),
                SettingItem(
                    FacebookSettings.KEY_BLOCK_FEED_AUTO_REFRESH,
                    "Block feed auto refresh",
                    "Keeps your place in the news feed when you come back to Facebook. Pull down to refresh."
                ),
                SettingItem(
                    FacebookSettings.KEY_KEEP_POST_DATES,
                    "Keep post dates",
                    "Keeps the date under the poster's name. Prevents the subtitle from swapping to rotating details."
                )
            )
        ),
        Category(
            title = "Stories",
            items = listOf(
                SettingItem(
                    FacebookSettings.KEY_HIDE_SPONSORED_STORIES,
                    "Hide sponsored stories",
                    "Removes ad cards from the story viewer, so swiping only shows stories people posted."
                ),
                SettingItem(
                    FacebookSettings.KEY_HIDE_SUGGESTED_STORIES,
                    "Hide suggested stories",
                    "Removes stories Facebook suggests from people and Pages you don't follow, and friend suggestions from Stories tray."
                ),
                SettingItem(
                    FacebookSettings.KEY_VIEW_STORIES_ANONYMOUSLY,
                    "View stories anonymously",
                    "Keeps you off the viewer list of stories you watch."
                ),
                SettingItem(
                    FacebookSettings.KEY_STOP_STORY_AUTO_ADVANCE,
                    "Stop Story auto-advance",
                    "Keeps each Story on screen until you tap or swipe."
                )
            )
        ),
        Category(
            title = "Reels and Watch",
            items = listOf(
                SettingItem(
                    FacebookSettings.KEY_HIDE_SPONSORED_REELS,
                    "Hide sponsored reels",
                    "Ads inside Reels, starting with the next batch Facebook loads."
                ),
                SettingItem(
                    FacebookSettings.KEY_HIDE_REEL_PROMPTS,
                    "Hide reel interest prompts",
                    "No 'Are you interested in this reel?' prompt on reels. The reel plays as usual."
                ),
                SettingItem(
                    FacebookSettings.KEY_DONT_SEND_REEL_WATCH_HISTORY,
                    "Don't send reel watch history",
                    "Stop sending watched-reel lists to Facebook. It uses them to rank your feed."
                ),
                SettingItem(
                    FacebookSettings.KEY_REELS_PIP,
                    "Reels picture-in-picture",
                    "Keeps vertical reels playing in a small window when leaving the Reels tab (Android 12+)."
                ),
                SettingItem(
                    FacebookSettings.KEY_DEFAULT_PLAYBACK_QUALITY,
                    "Default playback quality",
                    "Plays videos, reels and video stories at the chosen quality instead of Auto."
                )
            )
        ),
        Category(
            title = "Marketplace",
            items = listOf(
                SettingItem(
                    FacebookSettings.KEY_HIDE_SPONSORED_MARKETPLACE,
                    "Hide sponsored Marketplace listings",
                    "Ads and boosted listings in Marketplace's feed and search results."
                )
            )
        ),
        Category(
            title = "Search",
            items = listOf(
                SettingItem(
                    FacebookSettings.KEY_HIDE_SPONSORED_SEARCH_RESULTS,
                    "Hide sponsored search results",
                    "Ads between the results when you search Facebook. What you searched for stays."
                )
            )
        ),
        Category(
            title = "Notifications",
            items = listOf(
                SettingItem(
                    FacebookSettings.KEY_BLOCK_PROMO_NOTIFS,
                    "Block promotional notifications",
                    "Stops notifications for birthdays, trending videos, memories, and page digests."
                )
            )
        ),
        Category(
            title = "Appearance",
            items = listOf(
                SettingItem(
                    FacebookSettings.KEY_BOTTOM_TAB_BAR,
                    "Tab bar at the bottom",
                    "Put Facebook's tab bar at the bottom of the screen on accounts that have it at the top.",
                    restartRequired = true
                )
            )
        ),
        Category(
            title = "Privacy & Misc",
            items = listOf(
                SettingItem(
                    FacebookSettings.KEY_SANITIZE_SHARING_LINKS,
                    "Sanitize sharing links",
                    "Takes tracking tags such as mibextid, fbclid, and sfnsn off the links you share or copy."
                ),
                SettingItem(
                    FacebookSettings.KEY_BLOCK_AD_PREFETCH,
                    "Block background ad prefetch",
                    "Facebook doesn't download ads or its ad model in the background."
                ),
                SettingItem(
                    FacebookSettings.KEY_BLOCK_AD_TELEMETRY,
                    "Block ad telemetry",
                    "No screenshot watching for ads, and no reports of which apps you install."
                ),
                SettingItem(
                    FacebookSettings.KEY_DISABLE_AUDIENCE_NETWORK,
                    "Disable Audience Network",
                    "Facebook doesn't serve ads to other apps on this phone."
                ),
                SettingItem(
                    FacebookSettings.KEY_BLOCK_GAME_ADS,
                    "Block Instant Games ads",
                    "Blocks interstitial, rewarded, and banner ad requests inside Instant Games."
                ),
                SettingItem(
                    FacebookSettings.KEY_EXTERNAL_BROWSER,
                    "Open links in external browser",
                    "Opens outbound web links in your default browser instead of Facebook's in-app browser."
                )
            )
        )
    )

    fun show(activity: Activity) {
        FacebookSettings.init(activity)
        val context = activity
        val dp = context.resources.displayMetrics.density

        var activeCategory: Category? = null
        var searchQuery = ""

        var dialog: AlertDialog? = null

        val rootLayout = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#121212"))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.MATCH_PARENT
            )
        }

        // Header View
        val headerLayout = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding((16 * dp).toInt(), (14 * dp).toInt(), (16 * dp).toInt(), (12 * dp).toInt())
            setBackgroundColor(Color.parseColor("#1C1C1E"))
        }

        val backButton = TextView(context).apply {
            text = "←"
            textSize = 22f
            setTextColor(Color.WHITE)
            setPadding(0, 0, (16 * dp).toInt(), 0)
            visibility = View.GONE
        }

        val titleView = TextView(context).apply {
            text = "Hushfacebook"
            textSize = 20f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }

        val resetButton = TextView(context).apply {
            text = "Reset"
            textSize = 14f
            setTextColor(Color.parseColor("#FF9800"))
            setPadding((8 * dp).toInt(), 0, (8 * dp).toInt(), 0)
            setOnClickListener {
                FacebookSettings.resetToDefaults()
                android.widget.Toast.makeText(context, "Hushfacebook settings reset to defaults", android.widget.Toast.LENGTH_SHORT).show()
                dialog?.dismiss()
                show(activity)
            }
        }

        val closeButton = TextView(context).apply {
            text = "✕"
            textSize = 18f
            setTextColor(Color.parseColor("#AAAAAA"))
            setPadding((8 * dp).toInt(), 0, (4 * dp).toInt(), 0)
            setOnClickListener { dialog?.dismiss() }
        }

        headerLayout.addView(backButton)
        headerLayout.addView(titleView)
        headerLayout.addView(resetButton)
        headerLayout.addView(closeButton)
        rootLayout.addView(headerLayout)

        // Search Box
        val searchBox = EditText(context).apply {
            hint = "Search settings..."
            setHintTextColor(Color.parseColor("#777777"))
            setTextColor(Color.WHITE)
            textSize = 14f
            setBackgroundColor(Color.parseColor("#262628"))
            setPadding((12 * dp).toInt(), (10 * dp).toInt(), (12 * dp).toInt(), (10 * dp).toInt())
            val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                setMargins((16 * dp).toInt(), (12 * dp).toInt(), (16 * dp).toInt(), (8 * dp).toInt())
            }
            layoutParams = lp
        }
        rootLayout.addView(searchBox)

        val scrollView = ScrollView(context).apply {
            isFillViewport = true
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        }

        val contentContainer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((16 * dp).toInt(), (8 * dp).toInt(), (16 * dp).toInt(), (24 * dp).toInt())
        }
        scrollView.addView(contentContainer)
        rootLayout.addView(scrollView)

        fun render() {
            contentContainer.removeAllViews()

            if (searchQuery.isNotEmpty()) {
                backButton.visibility = View.VISIBLE
                titleView.text = "Search: $searchQuery"

                val matchedItems = CATEGORIES.flatMap { it.items }.filter {
                    it.title.contains(searchQuery, ignoreCase = true) || it.summary.contains(searchQuery, ignoreCase = true)
                }

                if (matchedItems.isEmpty()) {
                    val emptyView = TextView(context).apply {
                        text = "No matching settings found."
                        textSize = 14f
                        setTextColor(Color.parseColor("#888888"))
                        setPadding(0, (24 * dp).toInt(), 0, 0)
                    }
                    contentContainer.addView(emptyView)
                } else {
                    renderItemsList(context, dp, contentContainer, matchedItems)
                }
                return
            }

            if (activeCategory == null) {
                // Category Overview
                backButton.visibility = View.GONE
                titleView.text = "Hushfacebook"

                // Status Card at top
                val statusCard = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    setBackgroundColor(Color.parseColor("#1F2421"))
                    setPadding((14 * dp).toInt(), (12 * dp).toInt(), (14 * dp).toInt(), (12 * dp).toInt())
                    val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                        bottomMargin = (16 * dp).toInt()
                    }
                    layoutParams = lp
                }
                val statusTitle = TextView(context).apply {
                    text = "● Hushfacebook Active"
                    setTextColor(Color.parseColor("#4CAF50"))
                    textSize = 14f
                    setTypeface(null, Typeface.BOLD)
                }
                val statusDesc = TextView(context).apply {
                    val fbVersion = runCatching {
                        context.packageManager.getPackageInfo(context.packageName, 0).versionName
                    }.getOrNull() ?: "unknown"
                    text = "Morphe DexKit + Xposed Framework running on Facebook $fbVersion."
                    setTextColor(Color.parseColor("#A5D6A7"))
                    textSize = 12f
                    setPadding(0, (4 * dp).toInt(), 0, 0)
                }
                statusCard.addView(statusTitle)
                statusCard.addView(statusDesc)
                contentContainer.addView(statusCard)

                for (category in CATEGORIES) {
                    val card = LinearLayout(context).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        setBackgroundColor(Color.parseColor("#1C1C1E"))
                        setPadding((16 * dp).toInt(), (16 * dp).toInt(), (16 * dp).toInt(), (16 * dp).toInt())
                        val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                            bottomMargin = (8 * dp).toInt()
                        }
                        layoutParams = lp
                        isClickable = true
                        isFocusable = true
                    }

                    val catInfo = LinearLayout(context).apply {
                        orientation = LinearLayout.VERTICAL
                        layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                    }
                    val catTitle = TextView(context).apply {
                        text = category.title
                        textSize = 16f
                        setTextColor(Color.WHITE)
                        setTypeface(null, Typeface.BOLD)
                    }
                    val catSub = TextView(context).apply {
                        val count = category.items.size
                        text = "$count controls"
                        textSize = 12f
                        setTextColor(Color.parseColor("#888888"))
                        setPadding(0, (2 * dp).toInt(), 0, 0)
                    }
                    catInfo.addView(catTitle)
                    catInfo.addView(catSub)

                    val arrow = TextView(context).apply {
                        text = "›"
                        textSize = 22f
                        setTextColor(Color.parseColor("#666666"))
                    }

                    card.addView(catInfo)
                    card.addView(arrow)
                    card.setOnClickListener {
                        activeCategory = category
                        render()
                    }

                    contentContainer.addView(card)
                }
            } else {
                // Category Items View
                backButton.visibility = View.VISIBLE
                titleView.text = activeCategory!!.title

                renderItemsList(context, dp, contentContainer, activeCategory!!.items)
            }
        }

        backButton.setOnClickListener {
            if (searchQuery.isNotEmpty()) {
                searchBox.setText("")
            } else {
                activeCategory = null
                render()
            }
        }

        searchBox.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                searchQuery = s?.toString()?.trim() ?: ""
                render()
            }
            override fun afterTextChanged(s: Editable?) {}
        })

        render()

        dialog = AlertDialog.Builder(activity, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setView(rootLayout)
            .show()
    }

    private fun renderItemsList(
        context: Activity,
        dp: Float,
        container: LinearLayout,
        items: List<SettingItem>
    ) {
        for (item in items) {
            val isNexAlloyEnabled = FacebookSettings.isPatchEnabledInNexAlloy(item.key)

            val itemCard = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setBackgroundColor(Color.parseColor("#1C1C1E"))
                setPadding((16 * dp).toInt(), (14 * dp).toInt(), (16 * dp).toInt(), (14 * dp).toInt())
                val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = (8 * dp).toInt()
                }
                layoutParams = lp
            }

            val textLayout = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                setPadding(0, 0, (12 * dp).toInt(), 0)
            }

            val itemTitle = TextView(context).apply {
                text = item.title
                textSize = 15f
                setTextColor(if (isNexAlloyEnabled) Color.WHITE else Color.parseColor("#777777"))
                setTypeface(null, Typeface.BOLD)
            }
            textLayout.addView(itemTitle)

            val itemSummary = TextView(context).apply {
                text = item.summary
                textSize = 12f
                setTextColor(if (isNexAlloyEnabled) Color.parseColor("#999999") else Color.parseColor("#555555"))
                setPadding(0, (2 * dp).toInt(), 0, 0)
            }
            textLayout.addView(itemSummary)

            if (!isNexAlloyEnabled) {
                val disabledBanner = TextView(context).apply {
                    text = "⚠️ Disabled by NexAlloy Patch switch"
                    textSize = 11f
                    setTextColor(Color.parseColor("#FF9800"))
                    setTypeface(null, Typeface.BOLD)
                    setPadding(0, (4 * dp).toInt(), 0, 0)
                }
                textLayout.addView(disabledBanner)
            } else if (item.restartRequired) {
                val restartNote = TextView(context).apply {
                    text = "Restart Facebook after changing"
                    textSize = 11f
                    setTextColor(Color.parseColor("#81C784"))
                    setPadding(0, (2 * dp).toInt(), 0, 0)
                }
                textLayout.addView(restartNote)
            }

            val toggle = Switch(context).apply {
                isEnabled = isNexAlloyEnabled
                isChecked = if (isNexAlloyEnabled) {
                    FacebookSettings.isEnabled(item.key)
                } else {
                    false
                }
                setOnCheckedChangeListener { _, isChecked ->
                    if (isNexAlloyEnabled) {
                        FacebookSettings.setEnabled(item.key, isChecked)
                    }
                }
            }

            itemCard.addView(textLayout)
            itemCard.addView(toggle)
            container.addView(itemCard)

            if (item.key == FacebookSettings.KEY_DEFAULT_PLAYBACK_QUALITY) {
                val currentQuality = PlaybackQuality.fromFile(
                    FacebookSettings.getString(FacebookSettings.KEY_PLAYBACK_QUALITY, PlaybackQuality.HIGHEST.fileValue)
                )
                val qualityCard = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    setBackgroundColor(Color.parseColor("#1C1C1E"))
                    setPadding((16 * dp).toInt(), (12 * dp).toInt(), (16 * dp).toInt(), (12 * dp).toInt())
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply { bottomMargin = (8 * dp).toInt() }
                    isClickable = isNexAlloyEnabled
                    isFocusable = isNexAlloyEnabled
                }
                val qTitle = TextView(context).apply {
                    text = "Preferred playback quality"
                    textSize = 14f
                    setTextColor(if (isNexAlloyEnabled) Color.WHITE else Color.parseColor("#777777"))
                    setTypeface(null, Typeface.BOLD)
                }
                val qValue = TextView(context).apply {
                    text = currentQuality.displayName
                    textSize = 12f
                    setTextColor(if (isNexAlloyEnabled) Color.parseColor("#81C784") else Color.parseColor("#555555"))
                    setPadding(0, (2 * dp).toInt(), 0, 0)
                }
                qualityCard.addView(qTitle)
                qualityCard.addView(qValue)
                if (isNexAlloyEnabled) {
                    qualityCard.setOnClickListener {
                        val entries = PlaybackQuality.entries
                        val labels = entries.map { it.displayName }.toTypedArray()
                        val currentIdx = entries.indexOf(
                            PlaybackQuality.fromFile(
                                FacebookSettings.getString(FacebookSettings.KEY_PLAYBACK_QUALITY, PlaybackQuality.HIGHEST.fileValue)
                            )
                        ).coerceAtLeast(0)
                        AlertDialog.Builder(context)
                            .setTitle("Preferred playback quality")
                            .setSingleChoiceItems(labels, currentIdx) { dlg, which ->
                                val picked = entries[which]
                                FacebookSettings.setString(FacebookSettings.KEY_PLAYBACK_QUALITY, picked.fileValue)
                                qValue.text = picked.displayName
                                dlg.dismiss()
                            }
                            .setNegativeButton("Cancel", null)
                            .show()
                    }
                }
                container.addView(qualityCard)
            }
        }
    }
}
