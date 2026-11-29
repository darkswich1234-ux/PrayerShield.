package com.prayershield.app.ui

import android.annotation.SuppressLint
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.pose.Pose
import com.google.mlkit.vision.pose.PoseDetection
import com.google.mlkit.vision.pose.PoseLandmark
import com.google.mlkit.vision.pose.defaults.PoseDetectorOptions
import kotlin.math.abs

/**
 * Turns body landmarks into the four postures that make up a rak'ah.
 *
 * Everything is measured relative to the body itself (torso length, hips over
 * ankles), so distance from the camera and where the phone stands do not change
 * the answer. Nothing is stored: a frame is classified and dropped.
 */
object PrayerPose {

    const val STANDING = "standing"
    const val RUKU = "ruku"
    const val SUJUD = "sujud"
    const val JALSA = "jalsa"

    fun label(id: String?): String = when (id) {
        RUKU -> "Ruku"
        SUJUD -> "Sujud"
        JALSA -> "Jalsa"
        STANDING -> "Qiyam"
        else -> "Looking for you"
    }

    /**
     * Posture plus how sure the detector is, or null when this frame cannot answer.
     *
     * Reading a guess out of a partial body was the earlier bug: with only a head and
     * shoulders in frame every ratio collapses and the posture flickers. So a frame
     * only counts when the whole body is visible, large enough, and the measurement
     * falls clearly into one posture.
     */
    fun classify(pose: Pose): Pair<String, Float>? {
        val landmarks = listOf(
            PoseLandmark.NOSE,
            PoseLandmark.LEFT_SHOULDER,
            PoseLandmark.RIGHT_SHOULDER,
            PoseLandmark.LEFT_HIP,
            PoseLandmark.RIGHT_HIP,
            PoseLandmark.LEFT_ANKLE,
            PoseLandmark.RIGHT_ANKLE
        ).map { type -> pose.getPoseLandmark(type) ?: return null }

        if (landmarks.any { it.inFrameLikelihood < MIN_LIKELIHOOD }) return null

        val nose = landmarks[0]
        val shoulderY = (landmarks[1].position.y + landmarks[2].position.y) / 2f
        val hipY = (landmarks[3].position.y + landmarks[4].position.y) / 2f
        val ankleY = (landmarks[5].position.y + landmarks[6].position.y) / 2f

        // A body that fills less than this share of the frame is too far to read.
        val bodySpan = abs(ankleY - shoulderY)
        if (bodySpan < MIN_BODY_SPAN) return null

        val torso = abs(shoulderY - hipY).coerceAtLeast(bodySpan * 0.12f)

        // How upright the torso is: near 1 standing, near 0 lying flat.
        val verticality = torso / bodySpan
        // Head above the hips, in torso lengths. Negative means the head is below them.
        val headAboveHip = (hipY - nose.position.y) / torso
        // Hips over the ankles, in torso lengths: high standing, low kneeling.
        val hipRise = (ankleY - hipY) / torso

        val posture = when {
            // Head down at hip height with a folded torso is only sujud.
            headAboveHip < 0.1f && verticality < 0.6f -> SUJUD
            // Torso near horizontal but the head still up: ruku.
            verticality < 0.45f && headAboveHip >= 0.1f -> RUKU
            // Hips barely above the ankles: kneeling in jalsa.
            hipRise < 0.9f && verticality > 0.5f -> JALSA
            // Upright and tall: qiyam.
            verticality > 0.55f && hipRise > 1.1f -> STANDING
            // Anything in between is a transition; say nothing rather than guess.
            else -> return null
        }

        val confidence = landmarks.map { it.inFrameLikelihood }.average().toFloat()
        return posture to confidence.coerceIn(0f, 1f)
    }

    private const val MIN_LIKELIHOOD = 0.6f
    private const val MIN_BODY_SPAN = 0.18f
}

/** Runs pose detection on camera frames and reports what it sees. */
class PrayerPoseAnalyzer(private val onPose: (String, Float) -> Unit) : ImageAnalysis.Analyzer {

    private val detector = PoseDetection.getClient(
        PoseDetectorOptions.Builder()
            .setDetectorMode(PoseDetectorOptions.STREAM_MODE)
            .build()
    )

    private var busy = false

    @SuppressLint("UnsafeOptInUsageError")
    override fun analyze(imageProxy: ImageProxy) {
        // Drop frames instead of queueing them: stale frames waste battery and skew timing.
        if (busy) {
            imageProxy.close()
            return
        }
        val mediaImage = imageProxy.image ?: run {
            imageProxy.close()
            return
        }
        busy = true
        val image = InputImage.fromMediaImage(mediaImage, imageProxy.imageInfo.rotationDegrees)
        detector.process(image)
            // This build of the detector returns a single pose per frame.
            .addOnSuccessListener { pose: Pose ->
                PrayerPose.classify(pose)?.let { (posture, confidence) -> onPose(posture, confidence) }
            }
            .addOnCompleteListener {
                busy = false
                imageProxy.close()
            }
    }

    fun close() = detector.close()
}
