package com.example.webrtc

import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjection
import android.util.DisplayMetrics
import android.util.Log
import android.view.WindowManager
import org.webrtc.DataChannel
import org.webrtc.DefaultVideoDecoderFactory
import org.webrtc.DefaultVideoEncoderFactory
import org.webrtc.EglBase
import org.webrtc.IceCandidate
import org.webrtc.MediaConstraints
import org.webrtc.MediaStream
import org.webrtc.MediaStreamTrack
import org.webrtc.PeerConnection
import org.webrtc.PeerConnectionFactory
import org.webrtc.RendererCommon
import org.webrtc.RtpReceiver
import org.webrtc.RtpTransceiver
import org.webrtc.ScreenCapturerAndroid
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import org.webrtc.SurfaceTextureHelper
import org.webrtc.SurfaceViewRenderer
import org.webrtc.VideoSource
import org.webrtc.VideoTrack
import kotlin.math.roundToInt

class WebRtcManager(private val appContext: Context) {

    companion object {
        private const val TAG = "WebRtcManager"
        private const val VIDEO_TRACK_ID = "asire_screen_video"
        private const val STREAM_ID = "asire_screen_stream"
        private var factoryInitialized = false
    }

    val eglBase: EglBase by lazy { EglBase.create() }
    private var peerConnectionFactory: PeerConnectionFactory? = null
    private var peerConnection: PeerConnection? = null
    private var screenCapturer: ScreenCapturerAndroid? = null
    private var surfaceTextureHelper: SurfaceTextureHelper? = null
    private var videoSource: VideoSource? = null
    private var localVideoTrack: VideoTrack? = null
    private var remoteVideoTrack: VideoTrack? = null
    private var attachedRenderer: SurfaceViewRenderer? = null

    private val pendingCandidates = mutableListOf<IceCandidate>()
    private var remoteDescriptionSet = false

    interface Listener {
        fun onIceCandidate(candidate: IceCandidate)
        fun onIceConnectionStateChange(state: PeerConnection.IceConnectionState)
        fun onConnectionStateChange(state: PeerConnection.PeerConnectionState)
        fun onRemoteVideoTrack(track: VideoTrack)
        fun onError(message: String)
    }

    private fun ensureFactory(): PeerConnectionFactory {
        peerConnectionFactory?.let { return it }
        if (!factoryInitialized) {
            val initOptions = PeerConnectionFactory.InitializationOptions.builder(appContext)
                .setEnableInternalTracer(false)
                .createInitializationOptions()
            PeerConnectionFactory.initialize(initOptions)
            factoryInitialized = true
        }
        val encoderFactory = DefaultVideoEncoderFactory(
            eglBase.eglBaseContext,
            true,
            true,
        )
        val decoderFactory = DefaultVideoDecoderFactory(eglBase.eglBaseContext)
        val factory = PeerConnectionFactory.builder()
            .setVideoEncoderFactory(encoderFactory)
            .setVideoDecoderFactory(decoderFactory)
            .createPeerConnectionFactory()
        peerConnectionFactory = factory
        return factory
    }

    private fun buildRtcConfig(): PeerConnection.RTCConfiguration {
        val iceServers = WebRtcConfig.buildIceServers()
        return PeerConnection.RTCConfiguration(iceServers).apply {
            sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
            continualGatheringPolicy = PeerConnection.ContinualGatheringPolicy.GATHER_CONTINUALLY
            iceCandidatePoolSize = 4
            tcpCandidatePolicy = PeerConnection.TcpCandidatePolicy.ENABLED
            bundlePolicy = PeerConnection.BundlePolicy.MAXBUNDLE
            rtcpMuxPolicy = PeerConnection.RtcpMuxPolicy.REQUIRE
        }
    }

    private fun createObserver(listener: Listener): PeerConnection.Observer =
        object : PeerConnection.Observer {
            override fun onSignalingChange(state: PeerConnection.SignalingState?) = Unit
            override fun onIceConnectionChange(state: PeerConnection.IceConnectionState?) {
                if (state != null) {
                    Log.d(TAG, "ICE state: $state")
                    listener.onIceConnectionStateChange(state)
                }
            }

            override fun onConnectionChange(newState: PeerConnection.PeerConnectionState?) {
                if (newState != null) {
                    Log.d(TAG, "Connection state: $newState")
                    listener.onConnectionStateChange(newState)
                }
            }

            override fun onIceConnectionReceivingChange(receiving: Boolean) = Unit
            override fun onIceGatheringChange(state: PeerConnection.IceGatheringState?) = Unit
            override fun onIceCandidate(candidate: IceCandidate?) {
                if (candidate != null) {
                    listener.onIceCandidate(candidate)
                }
            }

            override fun onIceCandidatesRemoved(candidates: Array<out IceCandidate>?) = Unit
            override fun onAddStream(stream: MediaStream?) = Unit
            override fun onRemoveStream(stream: MediaStream?) = Unit
            override fun onDataChannel(channel: DataChannel?) = Unit
            override fun onRenegotiationNeeded() = Unit

            override fun onAddTrack(receiver: RtpReceiver?, streams: Array<out MediaStream>?) {
                val track = receiver?.track()
                if (track is VideoTrack) {
                    remoteVideoTrack = track
                    track.setEnabled(true)
                    attachedRenderer?.let { renderer ->
                        track.addSink(renderer)
                    }
                    listener.onRemoteVideoTrack(track)
                }
            }

            override fun onTrack(transceiver: RtpTransceiver?) {
                val track = transceiver?.receiver?.track()
                if (track is VideoTrack) {
                    remoteVideoTrack = track
                    track.setEnabled(true)
                    attachedRenderer?.let { renderer ->
                        track.addSink(renderer)
                    }
                    listener.onRemoteVideoTrack(track)
                }
            }
        }

    fun startSharerSession(
        projectionData: Intent,
        listener: Listener,
        onProjectionStopped: () -> Unit,
    ): Result<Unit> {
        return try {
            disposeSession()
            val factory = ensureFactory()
            val pc = factory.createPeerConnection(buildRtcConfig(), createObserver(listener))
                ?: return Result.failure(IllegalStateException("Could not create WebRTC connection."))
            peerConnection = pc
            remoteDescriptionSet = false
            pendingCandidates.clear()

            val capturer = ScreenCapturerAndroid(
                projectionData,
                object : MediaProjection.Callback() {
                    override fun onStop() {
                        Log.i(TAG, "MediaProjection stopped by system")
                        onProjectionStopped()
                    }
                }
            )
            screenCapturer = capturer

            val textureHelper = SurfaceTextureHelper.create("AsireCaptureThread", eglBase.eglBaseContext)
            surfaceTextureHelper = textureHelper

            val source = factory.createVideoSource(true)
            videoSource = source
            capturer.initialize(textureHelper, appContext, source.capturerObserver)

            val (captureWidth, captureHeight) = computeCaptureDimensions()
            capturer.startCapture(captureWidth, captureHeight, WebRtcConfig.CAPTURE_FPS)

            val track = factory.createVideoTrack(VIDEO_TRACK_ID, source)
            track.setEnabled(true)
            localVideoTrack = track
            val sender = pc.addTrack(track, listOf(STREAM_ID))
            // Keep bitrate capped gently so long-distance mobile networks stay smooth
            try {
                val params = sender.parameters
                params.encodings.forEach { enc ->
                    enc.maxBitrateBps = 2_200_000
                    enc.maxFramerate = WebRtcConfig.CAPTURE_FPS
                }
                sender.parameters = params
            } catch (e: Exception) {
                Log.w(TAG, "Could not apply sender bitrate cap: ${e.message}")
            }

            Result.success(Unit)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to start sharer session", e)
            disposeSession()
            Result.failure(e)
        }
    }

    fun startViewerSession(listener: Listener): Result<Unit> {
        return try {
            disposeSession()
            val factory = ensureFactory()
            val pc = factory.createPeerConnection(buildRtcConfig(), createObserver(listener))
                ?: return Result.failure(IllegalStateException("Could not create WebRTC connection."))
            pc.addTransceiver(
                MediaStreamTrack.MediaType.MEDIA_TYPE_VIDEO,
                RtpTransceiver.RtpTransceiverInit(RtpTransceiver.RtpTransceiverDirection.RECV_ONLY)
            )
            peerConnection = pc
            remoteDescriptionSet = false
            pendingCandidates.clear()
            Result.success(Unit)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to start viewer session", e)
            disposeSession()
            Result.failure(e)
        }
    }

    fun createOffer(
        iceRestart: Boolean,
        onSuccess: (String) -> Unit,
        onError: (String) -> Unit,
    ) {
        val pc = peerConnection ?: run {
            onError("WebRTC connection is not active.")
            return
        }
        val constraints = MediaConstraints().apply {
            mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveVideo", "false"))
            mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveAudio", "false"))
            if (iceRestart) {
                mandatory.add(MediaConstraints.KeyValuePair("IceRestart", "true"))
            }
        }
        pc.createOffer(object : SimpleSdpObserver() {
            override fun onCreateSuccess(desc: SessionDescription?) {
                if (desc == null) {
                    onError("Failed to create connection offer.")
                    return
                }
                pc.setLocalDescription(object : SimpleSdpObserver() {
                    override fun onSetSuccess() {
                        onSuccess(desc.description)
                    }

                    override fun onSetFailure(error: String?) {
                        onError(error ?: "Failed to set local offer.")
                    }
                }, desc)
            }

            override fun onCreateFailure(error: String?) {
                onError(error ?: "Failed to create WebRTC offer.")
            }
        }, constraints)
    }

    fun setRemoteAnswer(
        answerSdp: String,
        onSuccess: () -> Unit,
        onError: (String) -> Unit,
    ) {
        val pc = peerConnection ?: return
        val desc = SessionDescription(SessionDescription.Type.ANSWER, answerSdp)
        pc.setRemoteDescription(object : SimpleSdpObserver() {
            override fun onSetSuccess() {
                remoteDescriptionSet = true
                flushPendingCandidates(pc)
                onSuccess()
            }

            override fun onSetFailure(error: String?) {
                onError(error ?: "Failed to apply viewer answer.")
            }
        }, desc)
    }

    fun setRemoteOfferAndCreateAnswer(
        offerSdp: String,
        onSuccess: (String) -> Unit,
        onError: (String) -> Unit,
    ) {
        val pc = peerConnection ?: run {
            onError("Viewer connection is not ready.")
            return
        }
        val offerDesc = SessionDescription(SessionDescription.Type.OFFER, offerSdp)
        pc.setRemoteDescription(object : SimpleSdpObserver() {
            override fun onSetSuccess() {
                remoteDescriptionSet = true
                flushPendingCandidates(pc)
                val constraints = MediaConstraints().apply {
                    mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveVideo", "true"))
                    mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveAudio", "false"))
                }
                pc.createAnswer(object : SimpleSdpObserver() {
                    override fun onCreateSuccess(answer: SessionDescription?) {
                        if (answer == null) {
                            onError("Failed to create answer.")
                            return
                        }
                        pc.setLocalDescription(object : SimpleSdpObserver() {
                            override fun onSetSuccess() {
                                onSuccess(answer.description)
                            }

                            override fun onSetFailure(error: String?) {
                                onError(error ?: "Failed to set local answer.")
                            }
                        }, answer)
                    }

                    override fun onCreateFailure(error: String?) {
                        onError(error ?: "Failed to create WebRTC answer.")
                    }
                }, constraints)
            }

            override fun onSetFailure(error: String?) {
                onError(error ?: "Failed to apply sharer offer.")
            }
        }, offerDesc)
    }

    fun addRemoteIceCandidate(candidate: IceCandidate) {
        val pc = peerConnection ?: return
        synchronized(pendingCandidates) {
            if (!remoteDescriptionSet) {
                pendingCandidates.add(candidate)
                return
            }
        }
        try {
            pc.addIceCandidate(candidate)
        } catch (e: Exception) {
            Log.w(TAG, "Failed to add ICE candidate: ${e.message}")
        }
    }

    private fun flushPendingCandidates(pc: PeerConnection) {
        val toAdd = synchronized(pendingCandidates) {
            val copy = pendingCandidates.toList()
            pendingCandidates.clear()
            copy
        }
        toAdd.forEach { candidate ->
            try {
                pc.addIceCandidate(candidate)
            } catch (e: Exception) {
                Log.w(TAG, "Failed to add buffered ICE candidate: ${e.message}")
            }
        }
    }

    fun attachRenderer(renderer: SurfaceViewRenderer) {
        attachedRenderer = renderer
        remoteVideoTrack?.addSink(renderer)
    }

    fun detachRenderer(renderer: SurfaceViewRenderer) {
        remoteVideoTrack?.removeSink(renderer)
        if (attachedRenderer === renderer) {
            attachedRenderer = null
        }
    }

    fun initSurfaceRenderer(renderer: SurfaceViewRenderer, onFirstFrame: () -> Unit) {
        renderer.init(
            eglBase.eglBaseContext,
            object : RendererCommon.RendererEvents {
                override fun onFirstFrameRendered() {
                    onFirstFrame()
                }

                override fun onFrameResolutionChanged(width: Int, height: Int, rotation: Int) {
                    Log.d(TAG, "Remote video frame: ${width}x${height} rot=$rotation")
                }
            }
        )
        renderer.setScalingType(RendererCommon.ScalingType.SCALE_ASPECT_FIT)
        renderer.setEnableHardwareScaler(true)
        renderer.setMirror(false)
    }

    private fun computeCaptureDimensions(): Pair<Int, Int> {
        val wm = appContext.getSystemService(WindowManager::class.java)
        val metrics = DisplayMetrics()
        @Suppress("DEPRECATION")
        val display = wm?.defaultDisplay
        var rawW = 720
        var rawH = 1280
        if (display != null) {
            @Suppress("DEPRECATION")
            display.getRealMetrics(metrics)
            rawW = metrics.widthPixels.coerceAtLeast(360)
            rawH = metrics.heightPixels.coerceAtLeast(640)
        }
        val maxDim = WebRtcConfig.MAX_CAPTURE_DIMENSION_PX.toFloat()
        val scale = (maxDim / maxOf(rawW, rawH)).coerceAtMost(1f)
        // Encoders prefer even dimensions
        val w = ((rawW * scale).roundToInt() / 2) * 2
        val h = ((rawH * scale).roundToInt() / 2) * 2
        return w.coerceAtLeast(360) to h.coerceAtLeast(360)
    }

    fun disposeSession() {
        try {
            attachedRenderer?.let { renderer ->
                remoteVideoTrack?.removeSink(renderer)
            }
            remoteVideoTrack = null
        } catch (_: Exception) {
        }
        try {
            screenCapturer?.stopCapture()
        } catch (_: Exception) {
        }
        try {
            screenCapturer?.dispose()
        } catch (_: Exception) {
        }
        screenCapturer = null

        try {
            localVideoTrack?.dispose()
        } catch (_: Exception) {
        }
        localVideoTrack = null

        try {
            videoSource?.dispose()
        } catch (_: Exception) {
        }
        videoSource = null

        try {
            surfaceTextureHelper?.dispose()
        } catch (_: Exception) {
        }
        surfaceTextureHelper = null

        try {
            peerConnection?.close()
            peerConnection?.dispose()
        } catch (_: Exception) {
        }
        peerConnection = null

        synchronized(pendingCandidates) {
            pendingCandidates.clear()
        }
        remoteDescriptionSet = false
    }

    fun releaseAll() {
        disposeSession()
        try {
            peerConnectionFactory?.dispose()
        } catch (_: Exception) {
        }
        peerConnectionFactory = null
        try {
            eglBase.release()
        } catch (_: Exception) {
        }
    }

    private open class SimpleSdpObserver : SdpObserver {
        override fun onCreateSuccess(desc: SessionDescription?) = Unit
        override fun onSetSuccess() = Unit
        override fun onCreateFailure(error: String?) = Unit
        override fun onSetFailure(error: String?) = Unit
    }
}
