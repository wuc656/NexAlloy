package io.github.nexalloy.morphe.line

import io.github.nexalloy.morphe.line.ads.BlockLineAnalytics
import io.github.nexalloy.morphe.line.ads.HideLineAdViews
import io.github.nexalloy.morphe.line.ads.RemoveLineBannerAds
import io.github.nexalloy.morphe.line.call.SaveLineCallRecordingsToDevice
import io.github.nexalloy.morphe.line.call.UnlockLineCallRecording
import io.github.nexalloy.morphe.line.chat.KeepLineChatsUnread
import io.github.nexalloy.morphe.line.chat.KeepLineUnsentMessages
import io.github.nexalloy.morphe.line.home.HideLineHomeFeed
import io.github.nexalloy.morphe.line.home.HideLineHomeModules
import io.github.nexalloy.morphe.line.misc.HideLineAgentIButtons
import io.github.nexalloy.morphe.line.misc.HideLineAiFriendsButton
import io.github.nexalloy.morphe.line.misc.HideLineAiImageEdit
import io.github.nexalloy.morphe.line.misc.HideLineAttachMenuExtraTools
import io.github.nexalloy.morphe.line.misc.HideLineCommunityButton
import io.github.nexalloy.morphe.line.misc.HideLineNewItemBadges
import io.github.nexalloy.morphe.line.misc.OpenLineLinksInExternalBrowser
import io.github.nexalloy.morphe.line.navigation.HideLineShoppingTab
import io.github.nexalloy.morphe.line.navigation.HideLineTodayTab
import io.github.nexalloy.morphe.line.navigation.HideLineVoomTab
import io.github.nexalloy.morphe.line.navigation.HideLineWalletTab
import io.github.nexalloy.morphe.line.notification.ExpandLineChatNotifications
import io.github.nexalloy.morphe.line.notification.HideLineNotificationSuggestedReplies
import io.github.nexalloy.morphe.line.premium.DisableLinePremium

val LinePatches = arrayOf(
    HideLineAdViews,
    RemoveLineBannerAds,
    BlockLineAnalytics,
    HideLineVoomTab,
    HideLineShoppingTab,
    HideLineTodayTab,
    HideLineWalletTab,
    HideLineHomeModules,
    HideLineHomeFeed,
    DisableLinePremium,
    HideLineAgentIButtons,
    HideLineAiFriendsButton,
    HideLineAiImageEdit,
    HideLineCommunityButton,
    HideLineAttachMenuExtraTools,
    HideLineNewItemBadges,
    OpenLineLinksInExternalBrowser,
    KeepLineUnsentMessages,
    KeepLineChatsUnread,
    UnlockLineCallRecording,
    SaveLineCallRecordingsToDevice,
    HideLineNotificationSuggestedReplies,
    ExpandLineChatNotifications,
)
