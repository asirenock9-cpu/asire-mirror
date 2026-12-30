package com.example.service

import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.util.Log
import com.example.R
import com.example.data.SignalingRepository
import com.example.data.friendlyFirestoreMessage
import com.example.model.MirrorRole
import com.example.model.MirrorStatus
import com.example.model.MirrorUiState
import com.example.webrtc.WebRtcConfig
import com.example.webrtc.WebRtcManager
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.webrtc.IceCandidate
import org.webrtc.PeerConnection
import org.webrtc.SurfaceViewRenderer
import org.webrtc.VideoTrack

/**
 * Process-scoped coordinator bridging the mediaProjection foreground service,
 * Firestore signaling, WebRTC peer connection, automatic ICE restart, and Compose UI.
 */
object MirrorSessionController {

    private const val TAG = "MirrorController"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var appContext: Context? = null
    private var repository: SignalingRepository? = null
    private var webRtcManager: WebRtcManager? = null

    private var sessionObserverJob: Job? = null
    private var candidatesObserverJob: Job? = null
    private var disconnectGraceJob: Job? = null
    private var networkCallback: ConnectivityManager.NetworkCallback? = null

    private var currentCode: String = ""
    private var viewerUid: String = ""
    private var sharerUid: String = ""
    private var currentOfferSeq: Long = 0L
    private var lastAppliedOfferSeq: Long = 0L
    private var lastAppliedAnswerSeq: Long = 0L
    private var reconnectAttempt: Int = 0
    private var isStopping: Boolean = false
    private var lastIceState: PeerConnection.IceConnectionState = PeerConnection.IceConnectionState.NEW
    private val seenCandidateIds = mutableSetOf<String>()

    private val _uiState = MutableStateFlow(
        MirrorUiState(turnConfigured = WebRtcConfig.hasTurnConfigured)
    )
    val uiState: StateFlow<MirrorUiState> = _uiState.asStateFlow()

    var onNotificationUpdate: ((statusText: String) -> Unit)? = null
    var onRequestStopService: (() -> Unit)? = null

    fun ensureInitialized(context: Context) {
        val ctx = context.applicationContext
        if (appContext == null) {
            appContext = ctx
        }
        if (repository == null) {
            val dbId = ctx.getString(R.string.firestore_database_id)
            val db = FirebaseFirestore.getInstance(dbId)
            repository = SignalingRepository(db, Firebase.auth)
        }
        if (webRtcManager == null) {
            webRtcManager = WebRtcManager(ctx)
        }
        _uiState.update { it.copy(turnConfigured = WebRtcConfig.hasTurnConfigured) }
    }

    fun getWebRtcManager(context: Context): WebRtcManager {
        ensureInitialized(context)
        return checkNotNull(webRtcManager)
    }

    fun attachViewerRenderer(context: Context, renderer: SurfaceViewRenderer) {
        val rtc = getWebRtcManager(context)
        rtc.attachRenderer(renderer)
    }

    fun detachViewerRenderer(renderer: SurfaceViewRenderer) {
        webRtcManager?.detachRenderer(renderer)
    }

    fun resetToIdle() {
        _uiState.value = MirrorUiState(turnConfigured = WebRtcConfig.hasTurnConfigured)
    }

    // -------------------------------------------------------------------------
    //  VIEWER FLOW ("Watch Screen")
    // -------------------------------------------------------------------------
    fun startWatching(context: Context) {
        ensureInitialized(context)
        val repo = repository ?: return
        val uid = Firebase.auth.currentUser?.uid
        if (uid.isNullOrBlank()) {
            _uiState.value = MirrorUiState(
                role = MirrorRole.VIEWER,
                status = MirrorStatus.FAILED,
                statusDetail = "Anonymous Auth is not enabled on this backend yet. Open Setup Guide for Firebase Console steps.",
                turnConfigured = WebRtcConfig.hasTurnConfigured,
            )
            return
        }

        cleanupActiveSessionResources()
        isStopping = false
        viewerUid = uid
        sharerUid = ""
        currentOfferSeq = 0L
        lastAppliedOfferSeq = 0L
        lastAppliedAnswerSeq = 0L
        reconnectAttempt = 0
        seenCandidateIds.clear()

        _uiState.value = MirrorUiState(
            role = MirrorRole.VIEWER,
            status = MirrorStatus.WAITING,
            statusDetail = "Generating 6-digit linking code...",
            isBusy = true,
            turnConfigured = WebRtcConfig.hasTurnConfigured,
        )

        scope.launch {
            val result = repo.createWaitingSession()
            result.onSuccess { code ->
                if (isStopping) return@onSuccess
                currentCode = code
                _uiState.update {
                    it.copy(
                        code = code,
                        status = MirrorStatus.WAITING,
                        statusDetail = "Waiting for the other phone to enter this code",
                        isBusy = false,
                        errorMessage = null,
                    )
                }
                observeSessionForViewer(code)
            }.onFailure { error ->
                _uiState.update {
                    it.copy(
                        status = MirrorStatus.FAILED,
                        statusDetail = friendlyFirestoreMessage(error),
                        isBusy = false,
                        errorMessage = friendlyFirestoreMessage(error),
                    )
                }
            }
        }
    }

    private fun observeSessionForViewer(code: String) {
        val repo = repository ?: return
        sessionObserverJob?.cancel()
        sessionObserverJob = scope.launch {
            repo.observeSession(code)
                .catch { error ->
                    val fsError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (fsError == null && error is CancellationException) throw error
                    val root = fsError ?: error
                    Log.w(TAG, "Viewer session observer error", root)
                    if (!isStopping) {
                        _uiState.update {
                            it.copy(
                                status = MirrorStatus.FAILED,
                                statusDetail = friendlyFirestoreMessage(root),
                                isBusy = false,
                            )
                        }
                    }
                }
                .collect { session ->
                    if (isStopping) return@collect
                    if (session == null) {
                        handleRemoteEnded("Session was closed.")
                        return@collect
                    }

                    if (session.status == "ended") {
                        handleRemoteEnded(session.endedReason ?: "Stopped by the other phone.")
                        return@collect
                    }

                    val remoteSharer = session.sharerUid
                    if (!remoteSharer.isNullOrBlank() && sharerUid.isBlank()) {
                        sharerUid = remoteSharer
                        _uiState.update {
                            it.copy(
                                status = MirrorStatus.CONNECTING,
                                statusDetail = "Phone linked! Setting up live video...",
                            )
                        }
                    }

                    val offerSdp = session.offerSdp
                    if (
                        !remoteSharer.isNullOrBlank() &&
                        !offerSdp.isNullOrBlank() &&
                        session.offerSeq > lastAppliedOfferSeq
                    ) {
                        val isRestart = lastAppliedOfferSeq > 0L
                        lastAppliedOfferSeq = session.offerSeq
                        currentOfferSeq = session.offerSeq
                        handleIncomingOfferOnViewer(code, offerSdp, session.offerSeq, isRestart)
                    }
                }
        }
    }

    private fun handleIncomingOfferOnViewer(
        code: String,
        offerSdp: String,
        offerSeq: Long,
        isRestart: Boolean,
    ) {
        val rtc = webRtcManager ?: return
        val repo = repository ?: return

        if (!isRestart) {
            val initResult = rtc.startViewerSession(viewerRtcListener(code))
            if (initResult.isFailure) {
                val msg = initResult.exceptionOrNull()?.localizedMessage ?: "Failed to initialize video viewer."
                _uiState.update {
                    it.copy(status = MirrorStatus.FAILED, statusDetail = msg, errorMessage = msg)
                }
                return
            }
            observeRemoteCandidates(code, isSharer = false)
        } else {
            _uiState.update {
                it.copy(
                    status = MirrorStatus.CONNECTING,
                    statusDetail = "Connection interrupted — reconnecting...",
                )
            }
        }

        rtc.setRemoteOfferAndCreateAnswer(
            offerSdp = offerSdp,
            onSuccess = { answerSdp ->
                scope.launch {
                    repo.publishAnswer(code, answerSdp, offerSeq).onFailure { error ->
                        Log.w(TAG, "Failed to publish answer: ${error.message}")
                    }
                }
            },
            onError = { errorMsg ->
                _uiState.update {
                    it.copy(
                        status = MirrorStatus.FAILED,
                        statusDetail = errorMsg,
                        errorMessage = errorMsg,
                    )
                }
            },
        )
    }

    private fun viewerRtcListener(code: String) = object : WebRtcManager.Listener {
        override fun onIceCandidate(candidate: IceCandidate) {
            val repo = repository ?: return
            val vUid = viewerUid
            val sUid = sharerUid
            if (vUid.isBlank() || sUid.isBlank()) return
            scope.launch {
                repo.addIceCandidate(
                    code = code,
                    isSharer = false,
                    viewerUid = vUid,
                    sharerUid = sUid,
                    sdpMid = candidate.sdpMid,
                    sdpMLineIndex = candidate.sdpMLineIndex,
                    candidate = candidate.sdp,
                    round = currentOfferSeq,
                )
            }
        }

        override fun onIceConnectionStateChange(state: PeerConnection.IceConnectionState) {
            scope.launch {
                lastIceState = state
                if (isStopping) return@launch
                when (state) {
                    PeerConnection.IceConnectionState.CONNECTED,
                    PeerConnection.IceConnectionState.COMPLETED -> {
                        disconnectGraceJob?.cancel()
                        _uiState.update {
                            it.copy(
                                status = MirrorStatus.CONNECTED,
                                statusDetail = "Live screen stream active",
                                errorMessage = null,
                            )
                        }
                        repository?.updateSessionStatus(code, "connected")
                    }

                    PeerConnection.IceConnectionState.CHECKING -> {
                        if (_uiState.value.status != MirrorStatus.CONNECTED) {
                            _uiState.update {
                                it.copy(
                                    status = MirrorStatus.CONNECTING,
                                    statusDetail = "Connecting across the internet...",
                                )
                            }
                        }
                    }

                    PeerConnection.IceConnectionState.DISCONNECTED -> {
                        _uiState.update {
                            it.copy(
                                status = MirrorStatus.CONNECTING,
                                statusDetail = "Signal paused — waiting to reconnect...",
                            )
                        }
                    }

                    PeerConnection.IceConnectionState.FAILED -> {
                        val turnHint = if (!WebRtcConfig.hasTurnConfigured) {
                            " Mobile networks may need TURN credentials in TurnConfig.kt."
                        } else ""
                        _uiState.update {
                            it.copy(
                                status = MirrorStatus.FAILED,
                                statusDetail = "Direct video link failed.$turnHint",
                            )
                        }
                    }

                    PeerConnection.IceConnectionState.CLOSED -> {
                        if (!isStopping && _uiState.value.status != MirrorStatus.FAILED) {
                            _uiState.update {
                                it.copy(
                                    status = MirrorStatus.DISCONNECTED,
                                    statusDetail = "Video stream closed.",
                                )
                            }
                        }
                    }

                    else -> Unit
                }
            }
        }

        override fun onConnectionStateChange(state: PeerConnection.PeerConnectionState) = Unit

        override fun onRemoteVideoTrack(track: VideoTrack) {
            scope.launch {
                _uiState.update { it.copy(hasRemoteFrame = true) }
            }
        }

        override fun onError(message: String) {
            scope.launch {
                _uiState.update {
                    it.copy(status = MirrorStatus.FAILED, statusDetail = message, errorMessage = message)
                }
            }
        }
    }

    fun markFirstFrameRendered() {
        _uiState.update {
            it.copy(
                hasRemoteFrame = true,
                status = MirrorStatus.CONNECTED,
                statusDetail = "Live screen stream active",
            )
        }
    }

    // -------------------------------------------------------------------------
    //  SHARER FLOW ("Share My Screen") — called AFTER startForeground()
    // -------------------------------------------------------------------------
    fun startSharerInsideService(
        context: Context,
        code: String,
        projectionData: Intent,
    ) {
        ensureInitialized(context)
        val repo = repository ?: return
        val rtc = webRtcManager ?: return
        val uid = Firebase.auth.currentUser?.uid
        if (uid.isNullOrBlank()) {
            _uiState.value = MirrorUiState(
                role = MirrorRole.SHARER,
                status = MirrorStatus.FAILED,
                statusDetail = "Anonymous Auth is not enabled on this backend yet. Open Setup Guide for Firebase Console steps.",
                code = code,
                turnConfigured = WebRtcConfig.hasTurnConfigured,
            )
            onRequestStopService?.invoke()
            return
        }

        cleanupActiveSessionResources()
        isStopping = false
        currentCode = code
        sharerUid = uid
        viewerUid = ""
        currentOfferSeq = 0L
        lastAppliedAnswerSeq = 0L
        reconnectAttempt = 0
        seenCandidateIds.clear()

        _uiState.value = MirrorUiState(
            role = MirrorRole.SHARER,
            status = MirrorStatus.CONNECTING,
            statusDetail = "Linking with code $code...",
            code = code,
            isBusy = true,
            turnConfigured = WebRtcConfig.hasTurnConfigured,
        )
        onNotificationUpdate?.invoke("Connecting to code $code...")

        scope.launch {
            val joinResult = repo.joinSessionAsSharer(code)
            val joinedSession = joinResult.getOrElse { error ->
                val friendly = when (error) {
                    is IllegalStateException, is IllegalArgumentException ->
                        error.message ?: friendlyFirestoreMessage(error)
                    else -> friendlyFirestoreMessage(error)
                }
                _uiState.update {
                    it.copy(
                        status = MirrorStatus.FAILED,
                        statusDetail = friendly,
                        isBusy = false,
                        errorMessage = friendly,
                    )
                }
                onRequestStopService?.invoke()
                return@launch
            }

            viewerUid = joinedSession.viewerUid

            val captureResult = rtc.startSharerSession(
                projectionData = projectionData,
                listener = sharerRtcListener(code),
                onProjectionStopped = {
                    scope.launch {
                        stopSession(reason = "Screen capture stopped on phone")
                    }
                },
            )
            if (captureResult.isFailure) {
                val msg = captureResult.exceptionOrNull()?.localizedMessage
                    ?: "Could not start screen capture."
                _uiState.update {
                    it.copy(
                        status = MirrorStatus.FAILED,
                        statusDetail = msg,
                        isBusy = false,
                        errorMessage = msg,
                    )
                }
                repo.endSession(code, "sharer", msg)
                onRequestStopService?.invoke()
                return@launch
            }

            registerNetworkCallback()
            observeSessionForSharer(code)
            observeRemoteCandidates(code, isSharer = true)
            publishNewOffer(code = code, iceRestart = false)
        }
    }

    private fun publishNewOffer(code: String, iceRestart: Boolean) {
        val rtc = webRtcManager ?: return
        val repo = repository ?: return
        val nextSeq = currentOfferSeq + 1L
        currentOfferSeq = nextSeq

        rtc.createOffer(
            iceRestart = iceRestart,
            onSuccess = { offerSdp ->
                scope.launch {
                    repo.publishOffer(code, offerSdp, nextSeq).onSuccess {
                        if (!isStopping) {
                            val detail = if (iceRestart) {
                                "Reconnecting (attempt $reconnectAttempt of ${WebRtcConfig.MAX_RECONNECT_ATTEMPTS})..."
                            } else {
                                "Waiting for viewer to accept stream..."
                            }
                            _uiState.update {
                                it.copy(
                                    status = MirrorStatus.CONNECTING,
                                    statusDetail = detail,
                                    isBusy = false,
                                    reconnectAttempt = reconnectAttempt,
                                )
                            }
                            onNotificationUpdate?.invoke(detail)
                        }
                    }.onFailure { error ->
                        val friendly = friendlyFirestoreMessage(error)
                        _uiState.update {
                            it.copy(
                                status = MirrorStatus.FAILED,
                                statusDetail = friendly,
                                isBusy = false,
                                errorMessage = friendly,
                            )
                        }
                    }
                }
            },
            onError = { errorMsg ->
                _uiState.update {
                    it.copy(
                        status = MirrorStatus.FAILED,
                        statusDetail = errorMsg,
                        isBusy = false,
                        errorMessage = errorMsg,
                    )
                }
            },
        )
    }

    private fun observeSessionForSharer(code: String) {
        val repo = repository ?: return
        sessionObserverJob?.cancel()
        sessionObserverJob = scope.launch {
            repo.observeSession(code)
                .catch { error ->
                    val fsError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (fsError == null && error is CancellationException) throw error
                    val root = fsError ?: error
                    Log.w(TAG, "Sharer session observer error", root)
                    if (!isStopping) {
                        _uiState.update {
                            it.copy(
                                status = MirrorStatus.FAILED,
                                statusDetail = friendlyFirestoreMessage(root),
                                isBusy = false,
                            )
                        }
                    }
                }
                .collect { session ->
                    if (isStopping) return@collect
                    if (session == null) {
                        handleRemoteEnded("Viewer closed the session.")
                        return@collect
                    }
                    if (session.status == "ended") {
                        handleRemoteEnded(session.endedReason ?: "Stopped by viewer.")
                        return@collect
                    }
                    val answerSdp = session.answerSdp
                    if (!answerSdp.isNullOrBlank() && session.answerSeq > lastAppliedAnswerSeq) {
                        lastAppliedAnswerSeq = session.answerSeq
                        webRtcManager?.setRemoteAnswer(
                            answerSdp = answerSdp,
                            onSuccess = {
                                Log.d(TAG, "Applied viewer answer seq=${session.answerSeq}")
                            },
                            onError = { msg ->
                                Log.w(TAG, "Answer apply error: $msg")
                            },
                        )
                    }
                }
        }
    }

    private fun sharerRtcListener(code: String) = object : WebRtcManager.Listener {
        override fun onIceCandidate(candidate: IceCandidate) {
            val repo = repository ?: return
            val vUid = viewerUid
            val sUid = sharerUid
            if (vUid.isBlank() || sUid.isBlank()) return
            scope.launch {
                repo.addIceCandidate(
                    code = code,
                    isSharer = true,
                    viewerUid = vUid,
                    sharerUid = sUid,
                    sdpMid = candidate.sdpMid,
                    sdpMLineIndex = candidate.sdpMLineIndex,
                    candidate = candidate.sdp,
                    round = currentOfferSeq,
                )
            }
        }

        override fun onIceConnectionStateChange(state: PeerConnection.IceConnectionState) {
            scope.launch {
                lastIceState = state
                if (isStopping) return@launch
                when (state) {
                    PeerConnection.IceConnectionState.CONNECTED,
                    PeerConnection.IceConnectionState.COMPLETED -> {
                        disconnectGraceJob?.cancel()
                        reconnectAttempt = 0
                        _uiState.update {
                            it.copy(
                                status = MirrorStatus.CONNECTED,
                                statusDetail = "Sharing your screen live",
                                reconnectAttempt = 0,
                                isBusy = false,
                                errorMessage = null,
                            )
                        }
                        onNotificationUpdate?.invoke("Live stream active for code $code")
                        repository?.updateSessionStatus(code, "connected")
                    }

                    PeerConnection.IceConnectionState.DISCONNECTED -> {
                        _uiState.update {
                            it.copy(
                                status = MirrorStatus.CONNECTING,
                                statusDetail = "Network dropped — reconnecting...",
                            )
                        }
                        onNotificationUpdate?.invoke("Network dropped — reconnecting...")
                        scheduleIceRestart(code, WebRtcConfig.DISCONNECTED_GRACE_MS)
                    }

                    PeerConnection.IceConnectionState.FAILED -> {
                        scheduleIceRestart(code, WebRtcConfig.RECONNECT_BACKOFF_MS)
                    }

                    PeerConnection.IceConnectionState.CLOSED -> {
                        if (!isStopping && _uiState.value.status != MirrorStatus.FAILED) {
                            _uiState.update {
                                it.copy(
                                    status = MirrorStatus.DISCONNECTED,
                                    statusDetail = "Screen sharing ended.",
                                )
                            }
                        }
                    }

                    else -> Unit
                }
            }
        }

        override fun onConnectionStateChange(state: PeerConnection.PeerConnectionState) = Unit
        override fun onRemoteVideoTrack(track: VideoTrack) = Unit

        override fun onError(message: String) {
            scope.launch {
                _uiState.update {
                    it.copy(status = MirrorStatus.FAILED, statusDetail = message, errorMessage = message)
                }
            }
        }
    }

    private fun scheduleIceRestart(code: String, delayMs: Long) {
        if (isStopping || _uiState.value.role != MirrorRole.SHARER) return
        disconnectGraceJob?.cancel()
        disconnectGraceJob = scope.launch {
            delay(delayMs)
            if (isStopping) return@launch
            if (
                lastIceState == PeerConnection.IceConnectionState.CONNECTED ||
                lastIceState == PeerConnection.IceConnectionState.COMPLETED
            ) {
                return@launch
            }
            if (reconnectAttempt >= WebRtcConfig.MAX_RECONNECT_ATTEMPTS) {
                val turnHint = if (!WebRtcConfig.hasTurnConfigured) {
                    " Add real TURN credentials in TurnConfig.kt for mobile networks."
                } else ""
                val msg = "Connection lost after ${WebRtcConfig.MAX_RECONNECT_ATTEMPTS} tries.$turnHint"
                _uiState.update {
                    it.copy(
                        status = MirrorStatus.FAILED,
                        statusDetail = msg,
                        errorMessage = msg,
                    )
                }
                onNotificationUpdate?.invoke("Connection failed")
                return@launch
            }
            reconnectAttempt += 1
            publishNewOffer(code = code, iceRestart = true)
        }
    }

    private fun observeRemoteCandidates(code: String, isSharer: Boolean) {
        val repo = repository ?: return
        candidatesObserverJob?.cancel()
        candidatesObserverJob = scope.launch {
            repo.observeRemoteCandidates(code, isSharer)
                .catch { error ->
                    val fsError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (fsError == null && error is CancellationException) throw error
                    Log.w(TAG, "Candidate listener error", fsError ?: error)
                }
                .collect { candidates ->
                    candidates.forEach { doc ->
                        if (doc.round < currentOfferSeq) return@forEach
                        if (!seenCandidateIds.add(doc.id)) return@forEach
                        if (doc.candidate.isNotBlank()) {
                            webRtcManager?.addRemoteIceCandidate(
                                IceCandidate(doc.sdpMid, doc.sdpMLineIndex.toInt(), doc.candidate)
                            )
                        }
                    }
                }
        }
    }

    private fun registerNetworkCallback() {
        val ctx = appContext ?: return
        unregisterNetworkCallback()
        val cm = ctx.getSystemService(ConnectivityManager::class.java) ?: return
        val req = NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .build()
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                scope.launch {
                    if (
                        !isStopping &&
                        _uiState.value.role == MirrorRole.SHARER &&
                        currentCode.isNotBlank() &&
                        (lastIceState == PeerConnection.IceConnectionState.DISCONNECTED ||
                            lastIceState == PeerConnection.IceConnectionState.FAILED)
                    ) {
                        Log.i(TAG, "Internet restored — triggering immediate ICE restart")
                        scheduleIceRestart(currentCode, 600L)
                    }
                }
            }
        }
        try {
            cm.registerNetworkCallback(req, callback)
            networkCallback = callback
        } catch (e: Exception) {
            Log.w(TAG, "Could not register network callback: ${e.message}")
        }
    }

    private fun unregisterNetworkCallback() {
        val ctx = appContext ?: return
        val cb = networkCallback ?: return
        try {
            ctx.getSystemService(ConnectivityManager::class.java)?.unregisterNetworkCallback(cb)
        } catch (_: Exception) {
        }
        networkCallback = null
    }

    private fun handleRemoteEnded(reason: String) {
        val role = _uiState.value.role
        val code = _uiState.value.code
        isStopping = true
        cleanupActiveSessionResources()
        _uiState.value = MirrorUiState(
            role = role,
            status = MirrorStatus.DISCONNECTED,
            statusDetail = reason,
            code = code,
            turnConfigured = WebRtcConfig.hasTurnConfigured,
        )
        if (role == MirrorRole.SHARER) {
            onRequestStopService?.invoke()
        }
    }

    fun stopSession(reason: String = "Stopped by you") {
        if (isStopping && _uiState.value.status == MirrorStatus.DISCONNECTED) return
        val role = _uiState.value.role
        val code = currentCode
        val endedBy = if (role == MirrorRole.SHARER) "sharer" else "viewer"
        isStopping = true

        cleanupActiveSessionResources()

        _uiState.value = MirrorUiState(
            role = role,
            status = MirrorStatus.DISCONNECTED,
            statusDetail = reason,
            code = code,
            turnConfigured = WebRtcConfig.hasTurnConfigured,
        )

        if (code.isNotBlank() && Firebase.auth.currentUser != null) {
            scope.launch {
                repository?.endSession(code, endedBy, reason)
            }
        }
        if (role == MirrorRole.SHARER) {
            onRequestStopService?.invoke()
        }
    }

    suspend fun stopBeforeSignOut() {
        val role = _uiState.value.role
        val code = currentCode
        val endedBy = if (role == MirrorRole.SHARER) "sharer" else "viewer"
        isStopping = true
        cleanupActiveSessionResources()
        if (code.isNotBlank() && Firebase.auth.currentUser != null) {
            repository?.endSession(code, endedBy, "Signed out")
        }
        if (role == MirrorRole.SHARER) {
            onRequestStopService?.invoke()
        }
        resetToIdle()
    }

    private fun cleanupActiveSessionResources() {
        disconnectGraceJob?.cancel()
        disconnectGraceJob = null
        sessionObserverJob?.cancel()
        sessionObserverJob = null
        candidatesObserverJob?.cancel()
        candidatesObserverJob = null
        unregisterNetworkCallback()
        webRtcManager?.disposeSession()
        seenCandidateIds.clear()
        lastIceState = PeerConnection.IceConnectionState.NEW
        currentCode = ""
    }
}
