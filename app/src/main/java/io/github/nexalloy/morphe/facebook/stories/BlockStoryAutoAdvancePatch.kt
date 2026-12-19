package io.github.nexalloy.morphe.facebook.stories

import de.robv.android.xposed.XC_MethodHook
import io.github.nexalloy.morphe.facebook.settings.FacebookSettings
import io.github.nexalloy.morphe.findMethodDirect
import io.github.nexalloy.morphe.strings
import io.github.nexalloy.patch
import java.lang.reflect.Modifier

val storyAutoAdvanceMethod = findMethodDirect {
    findMethod {
        matcher {
            returnType = "void"
            strings("StoryviewerAutoPlayNavigationController.moveToNextBucketOrThread")
        }
    }.first { m ->
        !Modifier.isStatic(m.modifiers) &&
            m.paramTypeNames.size in 1..2 &&
            m.paramTypeNames[0] == "com.facebook.stories.model.StoryCard"
    }
}

val BlockStoryAutoAdvance = patch(
    name = "Stop Story auto-advance",
    description = "Keeps each Story on screen until you tap or swipe.",
) {
    runCatching {
        ::storyAutoAdvanceMethod.hookMethod(object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                if (FacebookSettings.isEnabled(FacebookSettings.KEY_STOP_STORY_AUTO_ADVANCE, false)) {
                    param.result = null
                }
            }
        })
    }
}
