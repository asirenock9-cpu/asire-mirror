package com.example.model

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

enum class AppScreen {
    HOME,
    SHARE,
    WATCH,
    SETUP_GUIDE,
}

enum class MirrorRole {
    NONE,
    SHARER,
    VIEWER,
}

enum class MirrorStatus(val label: String) {
    IDLE("Idle"),
    WAITING("Waiting"),
    CONNECTING("Connecting"),
    CONNECTED("Connected"),
    DISCONNECTED("Disconnected"),
    FAILED("Failed"),
}

@Keep
@IgnoreExtraProperties
data class MirrorSessionDoc(
    @DocumentId val code: String = "",
    val viewerUid: String = "",
    val sharerUid: String? = null,
    val status: String = "waiting",
    val offerSdp: String? = null,
    val offerType: String? = null,
    val offerSeq: Long = 0L,
    val answerSdp: String? = null,
    val answerType: String? = null,
    val answerSeq: Long = 0L,
    val endedReason: String? = null,
    val endedBy: String? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null,
)

@Keep
@IgnoreExtraProperties
data class IceCandidateDoc(
    @DocumentId val id: String = "",
    val viewerUid: String = "",
    val sharerUid: String = "",
    val senderUid: String = "",
    val sdpMid: String? = null,
    val sdpMLineIndex: Long = 0L,
    val candidate: String = "",
    val round: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null,
)

data class MirrorUiState(
    val role: MirrorRole = MirrorRole.NONE,
    val status: MirrorStatus = MirrorStatus.IDLE,
    val statusDetail: String = "",
    val code: String = "",
    val reconnectAttempt: Int = 0,
    val isBusy: Boolean = false,
    val errorMessage: String? = null,
    val hasRemoteFrame: Boolean = false,
    val turnConfigured: Boolean = false,
)
