package io.github.nexalloy

import android.content.Context
import io.github.nexalloy.hoodles.morphe.alltrails.AllTrailsPatches
import io.github.nexalloy.morphe.music.YTMusicPatches
import io.github.nexalloy.morphe.newx.NewXPatches
import io.github.nexalloy.morphe.reddit.RedditPatches
import io.github.nexalloy.morphe.youtube.YouTubePatches
import io.github.nexalloy.revanced.googlephotos.GooglePhotosPatches
import io.github.nexalloy.revanced.photomath.PhotomathPatches
import io.github.nexalloy.revanced.strava.StravaPatches
import io.github.nexalloy.morphe.facebook.FacebookPatches

internal const val YOUTUBE_PACKAGE_NAME = "com.google.android.youtube"

class RecommendedVersions(val stable: String, val experimental: String? = null) {
    fun format(context: Context): String {
        if (experimental == null) return stable
        return context.getString(R.string.recommended_version_pair, stable, experimental)
    }
}

// Latest non-experimental and experimental targets from each Morphe app's shared/Constants.kt.
private val youtubeVersions = RecommendedVersions(stable = "21.35.448", experimental = "21.50.524")
private val musicVersions = RecommendedVersions(stable = "9.35.54", experimental = "9.51.51")
private val redditVersions = RecommendedVersions(stable = "2026.40.0", experimental = "2026.51.0")

// Latest supported Piko NewX target.
private val xVersions = RecommendedVersions(stable = "12.53.0-prod.01")

class AppPatchInfo(
    val appName: String,
    val packageName: String,
    val patches: Array<Patch>,
    val supportedVersion: RecommendedVersions? = null,
)

val appPatchConfigurations = listOf(
    AppPatchInfo("YouTube", YOUTUBE_PACKAGE_NAME, YouTubePatches, youtubeVersions),
    AppPatchInfo("YT Music", "com.google.android.apps.youtube.music", YTMusicPatches, musicVersions),
    AppPatchInfo("Reddit", "com.reddit.frontpage", RedditPatches, redditVersions),
    AppPatchInfo("Google Photos", "com.google.android.apps.photos", GooglePhotosPatches),
    AppPatchInfo("Photomath", "com.microblink.photomath", PhotomathPatches),
    AppPatchInfo("Instagram", "com.instagram.android", arrayOf(io.github.nexalloy.morphe.instagram.ads.HideInstagramAds)),
    AppPatchInfo("Threads", "com.instagram.barcelona", arrayOf(io.github.nexalloy.morphe.threads.ads.HideThreadsAds)),
    AppPatchInfo("Strava", "com.strava", StravaPatches),
    AppPatchInfo("AllTrails", "com.alltrails.alltrails", AllTrailsPatches),
    AppPatchInfo("X", "com.twitter.android", NewXPatches, xVersions),
    AppPatchInfo("Facebook", "com.facebook.katana", FacebookPatches),
    AppPatchInfo("Messenger", "com.facebook.orca", io.github.nexalloy.morphe.messenger.MessengerPatches),
    AppPatchInfo("Telegram", "org.telegram.messenger", io.github.nexalloy.morphe.telegram.TelegramPatches),
    AppPatchInfo("Twitch", "tv.twitch.android.app", io.github.nexalloy.morphe.twitch.TwitchPatches),
    AppPatchInfo("LINE", "jp.naver.line.android", io.github.nexalloy.morphe.line.LinePatches),
)

internal val appPatchesByPackage = appPatchConfigurations.associateBy { it.packageName }
