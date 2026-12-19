package io.github.nexalloy.morphe.messenger.ads

import io.github.nexalloy.RequireAppVersion
import io.github.nexalloy.morphe.Fingerprint
import io.github.nexalloy.morphe.Opcode
import io.github.nexalloy.morphe.findMethodDirect
import io.github.nexalloy.morphe.findMethodListDirect
import io.github.nexalloy.morphe.opcodeEnum
import io.github.nexalloy.morphe.string
import io.github.nexalloy.morphe.strings
import java.lang.reflect.Modifier

internal const val IMMUTABLE_LIST_CLASS = "com.google.common.collect.ImmutableList"
internal const val IMMUTABLE_LIST_DESC = "Lcom/google/common/collect/ImmutableList;"
internal const val INBOX_ADS_ITEM_CLASS = "com.facebook.messaging.business.inboxads.common.InboxAdsItem"

/**
 * Messenger ItemListProcessor ads filter dispatchers.
 * Matches concrete methods returning ImmutableList, taking (..., ImmutableList, String),
 * and containing "messaging.inbox.itemlistprocessor.ItemListProcessorInterfaceSpec".
 */
val inboxAdsProcessorMethods = findMethodListDirect {
    findMethod {
        matcher {
            returnType = IMMUTABLE_LIST_CLASS
            strings("messaging.inbox.itemlistprocessor.ItemListProcessorInterfaceSpec")
        }
    }.filter { m ->
        !Modifier.isAbstract(m.modifiers) &&
            m.paramTypeNames.size >= 3 &&
            m.paramTypeNames[m.paramTypeNames.size - 2] == IMMUTABLE_LIST_CLASS &&
            m.paramTypeNames.last() == "java.lang.String"
    }
}

/**
 * Legacy Messenger (<=585) inbox ads item supplier.
 */
@RequireAppVersion(maxVersion = "585.99.99.99.99")
internal object LoadInboxAdsFingerprint : Fingerprint(
    definingClass = "Lcom/facebook/messaging/business/inboxads/plugins/inboxads/itemsupplier/InboxAdsItemSupplierImplementation;",
    returnType = "V",
    strings = listOf("ads_load_begin", "inbox_ads_fetch_start")
)

/**
 * Click-to-message ad entry event logger ("ad_id" + "page_id" or 588+ "ad_impression_client_token").
 */
val adEntryEventMethod = findMethodDirect {
    findMethod {
        matcher {
            returnType = "void"
            paramCount = 6
            strings("ad_id")
        }
    }.first { m ->
        Modifier.isStatic(m.modifiers) &&
            m.paramTypeNames.getOrNull(1) == "com.facebook.auth.usersession.FbUserSession" &&
            m.paramTypeNames.drop(2).all { it == "java.lang.String" } &&
            m.instructions.any { it.string == "page_id" || it.string == "ad_impression_client_token" }
    }
}

/**
 * InboxCustomizedImpressionTracker ("inbox2_vr") visibility callback.
 */
internal object InboxVisibilityEventFingerprint : Fingerprint(
    isStatic = false,
    returnType = "V",
    parameters = listOf("L", "Z"),
    strings = listOf("InboxCustomizedImpressionTracker", "inbox2_vr")
)

/**
 * Logger submit call inside InboxVisibilityEventFingerprint after "inbox2_vr" event construction.
 */
val inboxVisibilityLoggerMethod = findMethodDirect {
    val trackerMethod = InboxVisibilityEventFingerprint()
    val code = trackerMethod.instructions.toList()
    val eventIndex = code.indexOfFirst { it.string == "inbox2_vr" }
    require(eventIndex >= 0) { "inbox2_vr string instruction not found in $trackerMethod" }

    val eventTypeName = (maxOf(0, eventIndex - 4)..minOf(code.lastIndex, eventIndex + 4))
        .firstNotNullOfOrNull { idx ->
            code[idx].takeIf { it.opcodeEnum == Opcode.NEW_INSTANCE }?.classRef?.name
        }

    val afterCalls = code.drop(eventIndex + 1).mapNotNull { inst ->
        if (inst.opcodeEnum != Opcode.INVOKE_VIRTUAL &&
            inst.opcodeEnum != Opcode.INVOKE_VIRTUAL_RANGE &&
            inst.opcodeEnum != Opcode.INVOKE_INTERFACE &&
            inst.opcodeEnum != Opcode.INVOKE_INTERFACE_RANGE
        ) {
            return@mapNotNull null
        }
        inst.methodRef?.takeIf { ref ->
            ref.returnTypeName == "void" &&
                ref.paramTypeNames.size in 1..2 &&
                ref.declaredClassName != "com.facebook.fury.context.ReqContext"
        }
    }

    if (eventTypeName != null) {
        afterCalls.firstOrNull { ref ->
            ref.declaredClassName != eventTypeName && ref.paramTypeNames.firstOrNull() == eventTypeName
        } ?: afterCalls.firstOrNull { ref ->
            ref.declaredClassName != eventTypeName
        } ?: afterCalls.first()
    } else {
        afterCalls.first()
    }
}

/**
 * LatStatusJob ad attribution upload worker ("AttributionIdUpdate" + IAdvertisingIdService).
 */
val attributionUploadMethod = findMethodDirect {
    findMethod {
        matcher {
            returnType = "void"
            strings(
                "Failure while creating and sending attribution state through AttributionIdUpdate.",
                "com.google.android.gms.ads.identifier.internal.IAdvertisingIdService"
            )
        }
    }.first { m ->
        !Modifier.isAbstract(m.modifiers) &&
            m.paramTypeNames.any { it == "com.facebook.auth.usersession.FbUserSession" }
    }
}
