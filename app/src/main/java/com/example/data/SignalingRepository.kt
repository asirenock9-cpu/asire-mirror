package com.example.data

import android.content.Context
import com.example.R
import com.example.model.IceCandidateDoc
import com.example.model.MirrorSessionDoc
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import kotlin.random.Random

class SignalingRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = FirebaseAuth.getInstance(),
) {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    companion object {
        const val COLLECTION_SESSIONS = "mirror_sessions"
        const val SUB_SHARER_CANDIDATES = "sharerCandidates"
        const val SUB_VIEWER_CANDIDATES = "viewerCandidates"
        private val CODE_REGEX = Regex("^[0-9]{6}$")
        private const val MAX_CODE_ATTEMPTS = 8
    }

    private fun requireUserId(): String {
        val uid = auth.currentUser?.uid
        if (uid.isNullOrBlank()) {
            throw IllegalStateException(
                "Anonymous Auth is not enabled on this backend yet. Open Setup Guide for the Firebase Console step."
            )
        }
        return uid
    }

    private fun sessionDoc(code: String) = db.collection(COLLECTION_SESSIONS).document(code)

    suspend fun createWaitingSession(): Result<String> {
        var attemptedPath = COLLECTION_SESSIONS
        return try {
            val uid = requireUserId()
            repeat(MAX_CODE_ATTEMPTS) {
                val code = Random.nextInt(100_000, 1_000_000).toString()
                val docRef = sessionDoc(code)
                attemptedPath = docRef.path
                val existing = try {
                    docRef.get().await()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: FirebaseFirestoreException) {
                    if (e.code == FirebaseFirestoreException.Code.PERMISSION_DENIED) {
                        // Already claimed by another user — try another code.
                        return@repeat
                    }
                    throw e
                }

                if (existing.exists()) {
                    return@repeat
                }

                val payload = mapOf(
                    "viewerUid" to uid,
                    "status" to "waiting",
                    "offerSeq" to 0L,
                    "answerSeq" to 0L,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp(),
                )
                docRef.set(payload).await()
                return Result.success(code)
            }
            Result.failure(IllegalStateException("Could not reserve a unique 6-digit code. Please try again."))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, attemptedPath)
            Result.failure(e)
        }
    }

    suspend fun joinSessionAsSharer(code: String): Result<MirrorSessionDoc> {
        val cleanCode = code.trim()
        if (!CODE_REGEX.matches(cleanCode)) {
            return Result.failure(IllegalArgumentException("Enter a valid 6-digit code."))
        }
        val docRef = sessionDoc(cleanCode)
        return try {
            val uid = requireUserId()
            val snapshot = docRef.get().await()
            if (!snapshot.exists()) {
                return Result.failure(IllegalStateException("Code $cleanCode was not found. Make sure the other phone is showing Waiting."))
            }
            val session = snapshot.toObject(
                MirrorSessionDoc::class.java,
                DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
            ) ?: return Result.failure(IllegalStateException("Could not read session $cleanCode."))

            if (session.status != "waiting") {
                val msg = when (session.status) {
                    "ended" -> "Code $cleanCode has ended. Generate a new code on the viewer phone."
                    else -> "Code $cleanCode is already connected to another phone."
                }
                return Result.failure(IllegalStateException(msg))
            }

            if (session.sharerUid != null) {
                return Result.failure(IllegalStateException("Code $cleanCode is already in use."))
            }

            docRef.update(
                mapOf(
                    "sharerUid" to uid,
                    "status" to "connecting",
                    "updatedAt" to FieldValue.serverTimestamp(),
                )
            ).await()

            Result.success(
                session.copy(
                    code = cleanCode,
                    sharerUid = uid,
                    status = "connecting",
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docRef.path)
            Result.failure(e)
        }
    }

    suspend fun publishOffer(code: String, sdp: String, offerSeq: Long): Result<Unit> {
        val docRef = sessionDoc(code)
        return try {
            requireUserId()
            require(sdp.length in 1..60_000) { "Offer SDP size out of bounds" }
            docRef.update(
                mapOf(
                    "offerSdp" to sdp,
                    "offerType" to "offer",
                    "offerSeq" to offerSeq,
                    "status" to "connecting",
                    "updatedAt" to FieldValue.serverTimestamp(),
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docRef.path)
            Result.failure(e)
        }
    }

    suspend fun publishAnswer(code: String, sdp: String, answerSeq: Long): Result<Unit> {
        val docRef = sessionDoc(code)
        return try {
            requireUserId()
            require(sdp.length in 1..60_000) { "Answer SDP size out of bounds" }
            docRef.update(
                mapOf(
                    "answerSdp" to sdp,
                    "answerType" to "answer",
                    "answerSeq" to answerSeq,
                    "status" to "connecting",
                    "updatedAt" to FieldValue.serverTimestamp(),
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docRef.path)
            Result.failure(e)
        }
    }

    suspend fun updateSessionStatus(code: String, status: String): Result<Unit> {
        val docRef = sessionDoc(code)
        return try {
            requireUserId()
            docRef.update(
                mapOf(
                    "status" to status,
                    "updatedAt" to FieldValue.serverTimestamp(),
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docRef.path)
            Result.failure(e)
        }
    }

    suspend fun endSession(code: String, endedBy: String, reason: String): Result<Unit> {
        if (!CODE_REGEX.matches(code)) return Result.success(Unit)
        val docRef = sessionDoc(code)
        return try {
            requireUserId()
            val safeReason = reason.trim().ifBlank { "Session ended" }.take(200)
            val safeBy = if (endedBy == "sharer") "sharer" else "viewer"
            docRef.update(
                mapOf(
                    "status" to "ended",
                    "endedBy" to safeBy,
                    "endedReason" to safeReason,
                    "updatedAt" to FieldValue.serverTimestamp(),
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // If session was already ended by the other phone, rules block update — ignore gracefully.
            handleFirestoreError(e, OperationType.UPDATE, docRef.path)
            Result.failure(e)
        }
    }

    suspend fun addIceCandidate(
        code: String,
        isSharer: Boolean,
        viewerUid: String,
        sharerUid: String,
        sdpMid: String?,
        sdpMLineIndex: Int,
        candidate: String,
        round: Long,
    ): Result<Unit> {
        val subCollection = if (isSharer) SUB_SHARER_CANDIDATES else SUB_VIEWER_CANDIDATES
        val colRef = sessionDoc(code).collection(subCollection)
        var docPath = colRef.path
        return try {
            val uid = requireUserId()
            val docRef = colRef.document()
            docPath = docRef.path
            val payload = buildMap<String, Any> {
                put("viewerUid", viewerUid)
                put("sharerUid", sharerUid)
                put("senderUid", uid)
                if (!sdpMid.isNullOrEmpty()) {
                    put("sdpMid", sdpMid.take(64))
                }
                put("sdpMLineIndex", sdpMLineIndex.coerceIn(0, 64).toLong())
                put("candidate", candidate.take(2048))
                put("round", round.coerceIn(0L, 1000L))
                put("createdAt", FieldValue.serverTimestamp())
            }
            docRef.set(payload).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    fun observeSession(code: String): Flow<MirrorSessionDoc?> =
        sessionDoc(code).snapshots().map { snapshot ->
            if (!snapshot.exists()) null
            else snapshot.toObject(
                MirrorSessionDoc::class.java,
                DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
            )
        }

    fun observeRemoteCandidates(code: String, isSharer: Boolean): Flow<List<IceCandidateDoc>> {
        val uid = requireUserId()
        val subCollection = if (isSharer) SUB_VIEWER_CANDIDATES else SUB_SHARER_CANDIDATES
        val filterField = if (isSharer) "sharerUid" else "viewerUid"
        return sessionDoc(code)
            .collection(subCollection)
            .whereEqualTo(filterField, uid)
            .snapshots()
            .map { snapshot ->
                snapshot.toObjects(
                    IceCandidateDoc::class.java,
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                )
            }
    }
}
