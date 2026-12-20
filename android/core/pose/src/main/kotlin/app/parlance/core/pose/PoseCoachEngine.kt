package app.parlance.core.pose

import app.parlance.core.pose.PoseLandmarkType.LEFT_ANKLE
import app.parlance.core.pose.PoseLandmarkType.LEFT_EAR
import app.parlance.core.pose.PoseLandmarkType.LEFT_ELBOW
import app.parlance.core.pose.PoseLandmarkType.LEFT_EYE
import app.parlance.core.pose.PoseLandmarkType.LEFT_HEEL
import app.parlance.core.pose.PoseLandmarkType.LEFT_HIP
import app.parlance.core.pose.PoseLandmarkType.LEFT_INDEX
import app.parlance.core.pose.PoseLandmarkType.LEFT_KNEE
import app.parlance.core.pose.PoseLandmarkType.LEFT_MOUTH
import app.parlance.core.pose.PoseLandmarkType.LEFT_SHOULDER
import app.parlance.core.pose.PoseLandmarkType.LEFT_THUMB
import app.parlance.core.pose.PoseLandmarkType.LEFT_WRIST
import app.parlance.core.pose.PoseLandmarkType.NOSE
import app.parlance.core.pose.PoseLandmarkType.RIGHT_ANKLE
import app.parlance.core.pose.PoseLandmarkType.RIGHT_EAR
import app.parlance.core.pose.PoseLandmarkType.RIGHT_ELBOW
import app.parlance.core.pose.PoseLandmarkType.RIGHT_EYE
import app.parlance.core.pose.PoseLandmarkType.RIGHT_HEEL
import app.parlance.core.pose.PoseLandmarkType.RIGHT_HIP
import app.parlance.core.pose.PoseLandmarkType.RIGHT_INDEX
import app.parlance.core.pose.PoseLandmarkType.RIGHT_KNEE
import app.parlance.core.pose.PoseLandmarkType.RIGHT_MOUTH
import app.parlance.core.pose.PoseLandmarkType.RIGHT_SHOULDER
import app.parlance.core.pose.PoseLandmarkType.RIGHT_THUMB
import app.parlance.core.pose.PoseLandmarkType.RIGHT_WRIST
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * Pure-geometry real-time pose coach engine for X Pose (§17).
 *
 * Keeps only a short rolling window (<= [WINDOW_MS] ms) of derived numeric metrics for smoothing
 * and hysteresis — no coordinates or photos are persisted. Emits at most [MAX_INSTRUCTIONS]
 * instructions at a time and fires [PoseGuidance.isReady] only after [readyFrames] consecutive
 * passing frames (never triggers capture on its own).
 */
class PoseCoachEngine(
    private var preset: PosePreset = PosePreset.forCategory(PoseCategory.PRIMARY),
    private val minLandmarkConfidence: Float = 0.5f,
    private val holdFrames: Int = 3,
    private val clearFrames: Int = 2,
    private val readyFrames: Int = 5,
) {
    init {
        require(minLandmarkConfidence in 0f..1f) { "minLandmarkConfidence must be in 0..1." }
        require(holdFrames >= 1) { "holdFrames must be >= 1." }
        require(clearFrames >= 1) { "clearFrames must be >= 1." }
        require(readyFrames >= 1) { "readyFrames must be >= 1." }
    }

    private data class MetricSample(
        val timestampMs: Long,
        val headTiltDeg: Float?,
        val shoulderAngleDeg: Float?,
        val headroom: Float?,
        val horizontalOffset: Float?,
        val subjectHeightRatio: Float,
        val slouchRatio: Float?,
    )

    private val history = ArrayDeque<MetricSample>()
    private val seenStreaks = HashMap<PoseInstructionType, Int>()
    private val absentStreaks = HashMap<PoseInstructionType, Int>()
    private val activeInstructions = LinkedHashMap<PoseInstructionType, InstructionMagnitude>()
    private var readyStreak = 0

    /** Number of numeric samples currently held in the <= 2 second rolling window. */
    internal val historySize: Int get() = history.size

    fun setPreset(newPreset: PosePreset) {
        if (preset == newPreset) return
        preset = newPreset
        reset()
    }

    fun reset() {
        history.clear()
        seenStreaks.clear()
        absentStreaks.clear()
        activeInstructions.clear()
        readyStreak = 0
    }

    fun processFrame(frame: PoseFrame): PoseGuidance {
        evictOldHistory(frame.timestampMs)
        val raw = measureFrame(frame, preset, minLandmarkConfidence)
        history.addLast(
            MetricSample(
                timestampMs = frame.timestampMs,
                headTiltDeg = raw.headTiltDeg,
                shoulderAngleDeg = raw.shoulderAngleDeg,
                headroom = raw.headroom,
                horizontalOffset = raw.horizontalOffset,
                subjectHeightRatio = raw.subjectHeightRatio,
                slouchRatio = raw.slouchRatio,
            ),
        )
        while (history.size > MAX_WINDOW_SAMPLES) history.removeFirst()

        val smoothed = applySmoothing(raw)
        val rawFrameDefects = evaluateCandidates(raw, frame.cameraFacing, preset)
        val smoothedCandidates = evaluateCandidates(smoothed, frame.cameraFacing, preset)

        // Ready signal requires both the current raw frame and the smoothed pose to pass, so a
        // sudden movement out of frame drops isReady immediately rather than lingering via smoothing.
        if (raw.subjectVisible && rawFrameDefects.isEmpty() && smoothedCandidates.isEmpty()) {
            readyStreak++
        } else {
            readyStreak = 0
        }

        // Apply hysteresis to smoothed candidates so brief single-frame jitter does not flicker instructions.
        val candidateMap = smoothedCandidates.associateBy { it.type }
        for (type in PoseInstructionType.entries) {
            val candidate = candidateMap[type]
            if (candidate != null) {
                val streak = (seenStreaks[type] ?: 0) + 1
                seenStreaks[type] = streak
                absentStreaks.remove(type)
                if (streak >= holdFrames || type in activeInstructions) {
                    activeInstructions[type] = candidate.magnitude
                }
            } else {
                seenStreaks.remove(type)
                if (type in activeInstructions) {
                    val miss = (absentStreaks[type] ?: 0) + 1
                    if (miss >= clearFrames) {
                        activeInstructions.remove(type)
                        absentStreaks.remove(type)
                    } else {
                        absentStreaks[type] = miss
                    }
                }
            }
        }

        val ranked = activeInstructions.entries
            .sortedBy { it.key.priority }
            .take(MAX_INSTRUCTIONS)
            .map { (type, mag) -> PoseInstruction(type, mag) }

        return PoseGuidance(
            measurements = smoothed,
            instructions = ranked,
            isReady = readyStreak >= readyFrames,
            readyStreakFrames = readyStreak,
        )
    }

    private fun evictOldHistory(nowMs: Long) {
        val cutoff = nowMs - WINDOW_MS
        while (history.isNotEmpty() && history.first().timestampMs < cutoff) {
            history.removeFirst()
        }
    }

    private fun applySmoothing(raw: PoseMeasurements): PoseMeasurements {
        if (history.size <= 1) return raw
        val startIdx = max(0, history.size - SMOOTH_TAIL)
        val count = history.size - startIdx
        val avgTilt = averageNonNull(startIdx) { it.headTiltDeg }
        val avgShoulder = averageNonNull(startIdx) { it.shoulderAngleDeg }
        val avgHeadroom = averageNonNull(startIdx) { it.headroom }
        val avgOffset = averageNonNull(startIdx) { it.horizontalOffset }
        var sumHeight = 0f
        for (i in startIdx until history.size) sumHeight += history[i].subjectHeightRatio
        val avgHeight = sumHeight / count
        val avgSlouch = averageNonNull(startIdx) { it.slouchRatio }

        val distance = when {
            !raw.subjectVisible -> SubjectDistance.UNKNOWN
            avgHeight > preset.maxSubjectHeight -> SubjectDistance.TOO_CLOSE
            avgHeight < preset.minSubjectHeight -> SubjectDistance.TOO_FAR
            else -> SubjectDistance.IDEAL
        }
        val placement = classifyPlacement(avgOffset)

        return raw.copy(
            headTiltDeg = avgTilt,
            shoulderAngleDeg = avgShoulder,
            headroom = avgHeadroom,
            horizontalOffset = avgOffset,
            subjectHeightRatio = avgHeight,
            slouchRatio = avgSlouch,
            distance = distance,
            placement = placement,
        )
    }

    private fun averageNonNull(startIdx: Int, selector: (MetricSample) -> Float?): Float? {
        var sum = 0f
        var count = 0
        for (i in startIdx until history.size) {
            val v = selector(history[i]) ?: continue
            sum += v
            count++
        }
        return if (count > 0) sum / count else null
    }

    private fun evaluateCandidates(
        m: PoseMeasurements,
        camera: CameraFacing,
        preset: PosePreset,
    ): List<PoseInstruction> = buildList {
        if (!m.subjectVisible) {
            add(PoseInstruction(PoseInstructionType.SUBJECT_NOT_VISIBLE, InstructionMagnitude.LARGE))
            return@buildList
        }

        if (preset.preferredShotType == ShotType.FULL_BODY && m.shotType != ShotType.FULL_BODY) {
            add(PoseInstruction(PoseInstructionType.SHOW_FULL_BODY, InstructionMagnitude.LARGE))
        }

        when (m.distance) {
            SubjectDistance.TOO_CLOSE -> {
                val excess = m.subjectHeightRatio - preset.maxSubjectHeight
                add(PoseInstruction(PoseInstructionType.STEP_BACK, magnitude(excess, 0.04f, 0.10f)))
            }
            SubjectDistance.TOO_FAR -> {
                val deficit = preset.minSubjectHeight - m.subjectHeightRatio
                add(PoseInstruction(PoseInstructionType.STEP_CLOSER, magnitude(deficit, 0.05f, 0.14f)))
            }
            else -> Unit
        }

        m.headroom?.let { hr ->
            if (hr < preset.minHeadroom) {
                add(PoseInstruction(PoseInstructionType.MORE_HEADROOM, magnitude(preset.minHeadroom - hr, 0.02f, 0.05f)))
            } else if (hr > preset.maxHeadroom) {
                add(PoseInstruction(PoseInstructionType.LESS_HEADROOM, magnitude(hr - preset.maxHeadroom, 0.04f, 0.10f)))
            }
        }

        if (CroppedJoint.KNEES in m.croppedJoints) {
            add(PoseInstruction(PoseInstructionType.DONT_CROP_AT_KNEES, InstructionMagnitude.MEDIUM))
        }
        if (CroppedJoint.ANKLES in m.croppedJoints) {
            add(PoseInstruction(PoseInstructionType.DONT_CROP_AT_ANKLES, InstructionMagnitude.MEDIUM))
        }
        if (CroppedJoint.ELBOWS in m.croppedJoints) {
            add(PoseInstruction(PoseInstructionType.DONT_CROP_AT_ELBOWS, InstructionMagnitude.SMALL))
        }

        m.horizontalOffset?.let { offset ->
            val acceptable = if (preset.allowRuleOfThirds) {
                m.placement == FramingPlacement.CENTERED ||
                    m.placement == FramingPlacement.RULE_OF_THIRDS_LEFT ||
                    m.placement == FramingPlacement.RULE_OF_THIRDS_RIGHT ||
                    abs(offset) <= preset.maxHorizontalOffset
            } else {
                abs(offset) <= preset.maxHorizontalOffset
            }
            if (!acceptable) {
                val mag = magnitude(abs(offset) - preset.maxHorizontalOffset, 0.05f, 0.12f)
                // Subject is too far left (offset < 0) -> move right on screen (reversed for mirrored front cam).
                val moveRightOnScreen = offset < 0f
                val instruction = if (camera == CameraFacing.FRONT) {
                    if (moveRightOnScreen) PoseInstructionType.MOVE_LEFT else PoseInstructionType.MOVE_RIGHT
                } else {
                    if (moveRightOnScreen) PoseInstructionType.MOVE_RIGHT else PoseInstructionType.MOVE_LEFT
                }
                add(PoseInstruction(instruction, mag))
            }
        }

        when (m.cameraHeight) {
            CameraHeight.TOO_LOW -> add(PoseInstruction(PoseInstructionType.RAISE_CAMERA, InstructionMagnitude.MEDIUM))
            CameraHeight.TOO_HIGH -> add(PoseInstruction(PoseInstructionType.LOWER_CAMERA, InstructionMagnitude.MEDIUM))
            else -> Unit
        }

        m.slouchRatio?.let { slouch ->
            if (slouch < preset.minSlouchRatio) {
                add(PoseInstruction(PoseInstructionType.STRAIGHTEN_POSTURE, magnitude(preset.minSlouchRatio - slouch, 0.10f, 0.25f)))
            }
        }

        m.shoulderAngleDeg?.let { angle ->
            if (abs(angle) > preset.maxShoulderAngleDeg) {
                add(PoseInstruction(PoseInstructionType.RELAX_SHOULDERS, magnitude(abs(angle) - preset.maxShoulderAngleDeg, 4f, 10f)))
            }
        }

        m.headTiltDeg?.let { tilt ->
            if (abs(tilt) > preset.maxHeadTiltDeg) {
                val mag = magnitude(abs(tilt) - preset.maxHeadTiltDeg, 5f, 12f)
                // Positive tilt means right side lower -> tilt head left to level.
                val dir = if (tilt > 0f) PoseInstructionType.TILT_HEAD_LEFT else PoseInstructionType.TILT_HEAD_RIGHT
                add(PoseInstruction(dir, mag))
            }
        }

        m.chinHeightRatio?.let { chin ->
            if (chin > 0.72f) {
                add(PoseInstruction(PoseInstructionType.CHIN_UP, magnitude(chin - 0.72f, 0.06f, 0.14f)))
            } else if (chin < 0.28f) {
                add(PoseInstruction(PoseInstructionType.CHIN_DOWN, magnitude(0.28f - chin, 0.06f, 0.14f)))
            }
        }

        if (preset.requireHandsVisible && !m.handsVisible) {
            add(PoseInstruction(PoseInstructionType.SHOW_HANDS, InstructionMagnitude.SMALL))
        }
    }

    private fun magnitude(excess: Float, mediumThreshold: Float, largeThreshold: Float): InstructionMagnitude = when {
        excess >= largeThreshold -> InstructionMagnitude.LARGE
        excess >= mediumThreshold -> InstructionMagnitude.MEDIUM
        else -> InstructionMagnitude.SMALL
    }

    companion object {
        const val WINDOW_MS: Long = 2_000L
        const val MAX_INSTRUCTIONS: Int = 2
        private const val MAX_WINDOW_SAMPLES: Int = 120
        private const val SMOOTH_TAIL: Int = 4
        private const val JOINT_CROP_EDGE: Float = 0.94f
        private const val JOINT_CROP_SIDE_EDGE: Float = 0.04f

        /** Pure stateless measurement of a single frame (also useful in tests). */
        fun measureFrame(
            frame: PoseFrame,
            preset: PosePreset = PosePreset.forCategory(PoseCategory.PRIMARY),
            minConfidence: Float = 0.5f,
        ): PoseMeasurements {
            val aspect = frame.frameWidth.toFloat() / frame.frameHeight.toFloat()
            fun pt(type: PoseLandmarkType): NormalizedPoint? =
                frame.landmarks[type]?.takeIf { it.confidence >= minConfidence }

            val nose = pt(NOSE)
            val leftEye = pt(LEFT_EYE)
            val rightEye = pt(RIGHT_EYE)
            val leftEar = pt(LEFT_EAR)
            val rightEar = pt(RIGHT_EAR)
            val leftMouth = pt(LEFT_MOUTH)
            val rightMouth = pt(RIGHT_MOUTH)
            val leftShoulder = pt(LEFT_SHOULDER)
            val rightShoulder = pt(RIGHT_SHOULDER)
            val leftElbow = pt(LEFT_ELBOW)
            val rightElbow = pt(RIGHT_ELBOW)
            val leftWrist = pt(LEFT_WRIST)
            val rightWrist = pt(RIGHT_WRIST)
            val leftHip = pt(LEFT_HIP)
            val rightHip = pt(RIGHT_HIP)
            val leftKnee = pt(LEFT_KNEE)
            val rightKnee = pt(RIGHT_KNEE)
            val leftAnkle = pt(LEFT_ANKLE)
            val rightAnkle = pt(RIGHT_ANKLE)
            val leftHeel = pt(LEFT_HEEL)
            val rightHeel = pt(RIGHT_HEEL)

            val visiblePoints = frame.landmarks.values.filter { it.confidence >= minConfidence }
            val hasHeadOrShoulders = nose != null || (leftEye != null && rightEye != null) || (leftShoulder != null && rightShoulder != null)
            if (visiblePoints.size < 3 || !hasHeadOrShoulders) {
                return PoseMeasurements(
                    subjectVisible = false,
                    headTiltDeg = null,
                    headTurnRatio = null,
                    chinHeightRatio = null,
                    shoulderAngleDeg = null,
                    shoulderSquareness = null,
                    slouchRatio = null,
                    headroom = null,
                    subjectHeightRatio = 0f,
                    horizontalOffset = null,
                    placement = FramingPlacement.UNKNOWN,
                    croppedJoints = emptySet(),
                    handsVisible = false,
                    cameraHeight = CameraHeight.UNKNOWN,
                    distance = SubjectDistance.UNKNOWN,
                    shotType = ShotType.UNKNOWN,
                )
            }

            // Head tilt from eye line (left-most eye to right-most eye in image space).
            val headTiltDeg = if (leftEye != null && rightEye != null) {
                lineAngleDeg(leftEye, rightEye, aspect)
            } else null

            // Head turn from nose relative to ear midpoint.
            val headTurnRatio = if (nose != null && leftEar != null && rightEar != null) {
                val earMidX = (leftEar.x + rightEar.x) * 0.5f
                val halfEarSpan = max(0.01f, abs(leftEar.x - rightEar.x) * 0.5f)
                ((nose.x - earMidX) / halfEarSpan).coerceIn(-1.5f, 1.5f)
            } else null

            // Eye line Y & shoulder midpoint.
            val eyeLineY = when {
                leftEye != null && rightEye != null -> (leftEye.y + rightEye.y) * 0.5f
                nose != null -> nose.y - 0.03f
                else -> null
            }
            val shoulderMidY = when {
                leftShoulder != null && rightShoulder != null -> (leftShoulder.y + rightShoulder.y) * 0.5f
                leftShoulder != null -> leftShoulder.y
                rightShoulder != null -> rightShoulder.y
                else -> null
            }

            // Chin height relative to eye-to-shoulder span.
            val chinY = frame.faceHints?.chinY ?: when {
                leftMouth != null && rightMouth != null -> (leftMouth.y + rightMouth.y) * 0.5f + 0.03f
                nose != null -> nose.y + 0.06f
                else -> null
            }
            val chinHeightRatio = if (chinY != null && eyeLineY != null && shoulderMidY != null && shoulderMidY > eyeLineY + 0.02f) {
                ((chinY - eyeLineY) / (shoulderMidY - eyeLineY)).coerceIn(0f, 1.2f)
            } else null

            // Shoulder angle & squareness.
            val shoulderAngleDeg = if (leftShoulder != null && rightShoulder != null) {
                lineAngleDeg(leftShoulder, rightShoulder, aspect)
            } else null

            val shoulderWidth = if (leftShoulder != null && rightShoulder != null) {
                hypot((leftShoulder.x - rightShoulder.x) * aspect, leftShoulder.y - rightShoulder.y)
            } else null
            val earWidth = if (leftEar != null && rightEar != null) {
                hypot((leftEar.x - rightEar.x) * aspect, leftEar.y - rightEar.y)
            } else null
            val shoulderSquareness = if (shoulderWidth != null && earWidth != null && earWidth > 0.01f) {
                (shoulderWidth / (earWidth * 2.4f)).coerceIn(0f, 1.5f)
            } else null

            // Slouch: vertical elevation of ears above shoulders normalized by head size (eye-to-mouth or ear span).
            val earMidY = when {
                leftEar != null && rightEar != null -> (leftEar.y + rightEar.y) * 0.5f
                leftEar != null -> leftEar.y
                rightEar != null -> rightEar.y
                else -> null
            }
            val headScale = when {
                eyeLineY != null && chinY != null && chinY > eyeLineY + 0.01f -> chinY - eyeLineY
                earWidth != null && earWidth > 0.01f -> earWidth * 0.7f
                else -> null
            }
            val slouchRatio = if (earMidY != null && shoulderMidY != null && headScale != null && headScale > 0.01f) {
                ((shoulderMidY - earMidY) / headScale).coerceIn(-0.5f, 2.5f)
            } else null

            // Headroom (estimated top of head).
            val headTopY = frame.faceHints?.foreheadY ?: when {
                eyeLineY != null && headScale != null -> eyeLineY - headScale * 0.75f
                eyeLineY != null && shoulderMidY != null -> eyeLineY - max(0.03f, (shoulderMidY - eyeLineY) * 0.5f)
                eyeLineY != null -> eyeLineY - 0.05f
                else -> visiblePoints.minOf { it.y }
            }
            val headroom = headTopY.coerceIn(0f, 1f)

            // Subject vertical span & horizontal center.
            val maxY = visiblePoints.maxOf { it.y }.coerceIn(0f, 1f)
            val subjectHeightRatio = (maxY - headroom).coerceIn(0f, 1f)

            val centerX = when {
                leftShoulder != null && rightShoulder != null -> (leftShoulder.x + rightShoulder.x) * 0.5f
                nose != null -> nose.x
                else -> visiblePoints.map { it.x }.average().toFloat()
            }
            val horizontalOffset = (centerX - 0.5f).coerceIn(-0.5f, 0.5f)
            val placement = classifyPlacement(horizontalOffset)

            // Shot type.
            val hasAnkles = leftAnkle != null || rightAnkle != null || leftHeel != null || rightHeel != null
            val hasHipsOrElbows = leftHip != null || rightHip != null || leftElbow != null || rightElbow != null
            val shotType = when {
                hasAnkles -> ShotType.FULL_BODY
                hasHipsOrElbows -> ShotType.HALF_BODY
                else -> ShotType.HEADSHOT
            }

            // Joint crops at frame borders.
            val croppedJoints = buildSet {
                if (isCroppedAtBottom(leftKnee, leftAnkle) || isCroppedAtBottom(rightKnee, rightAnkle)) {
                    add(CroppedJoint.KNEES)
                }
                if (isCroppedAtBottom(leftAnkle, null) || isCroppedAtBottom(rightAnkle, null)) {
                    add(CroppedJoint.ANKLES)
                }
                if (isCroppedAtEdge(leftElbow, leftWrist) || isCroppedAtEdge(rightElbow, rightWrist)) {
                    add(CroppedJoint.ELBOWS)
                }
            }

            // Hands visible.
            val handPoints = listOfNotNull(leftWrist, rightWrist, pt(LEFT_INDEX), pt(RIGHT_INDEX), pt(LEFT_THUMB), pt(RIGHT_THUMB))
            val handsVisible = handPoints.any { it.x in 0.02f..0.98f && it.y in 0.02f..0.98f }

            // Camera height from eye line vertical position.
            val cameraHeight = when {
                eyeLineY == null -> CameraHeight.UNKNOWN
                eyeLineY < preset.minEyeLineY -> CameraHeight.TOO_LOW
                eyeLineY > preset.maxEyeLineY -> CameraHeight.TOO_HIGH
                else -> CameraHeight.EYE_LEVEL
            }

            val distance = when {
                subjectHeightRatio > preset.maxSubjectHeight -> SubjectDistance.TOO_CLOSE
                subjectHeightRatio < preset.minSubjectHeight -> SubjectDistance.TOO_FAR
                else -> SubjectDistance.IDEAL
            }

            return PoseMeasurements(
                subjectVisible = true,
                headTiltDeg = headTiltDeg,
                headTurnRatio = headTurnRatio,
                chinHeightRatio = chinHeightRatio,
                shoulderAngleDeg = shoulderAngleDeg,
                shoulderSquareness = shoulderSquareness,
                slouchRatio = slouchRatio,
                headroom = headroom,
                subjectHeightRatio = subjectHeightRatio,
                horizontalOffset = horizontalOffset,
                placement = placement,
                croppedJoints = croppedJoints,
                handsVisible = handsVisible,
                cameraHeight = cameraHeight,
                distance = distance,
                shotType = shotType,
            )
        }

        private fun lineAngleDeg(a: NormalizedPoint, b: NormalizedPoint, aspect: Float): Float {
            val left = if (a.x <= b.x) a else b
            val right = if (a.x <= b.x) b else a
            val dx = max(1e-5f, (right.x - left.x) * aspect)
            val dy = right.y - left.y
            return (atan2(dy.toDouble(), dx.toDouble()) * 180.0 / PI).toFloat()
        }

        private fun isCroppedAtBottom(joint: NormalizedPoint?, child: NormalizedPoint?): Boolean {
            if (joint == null) return false
            val childInside = child != null && child.y < 0.98f
            return joint.y >= JOINT_CROP_EDGE && !childInside
        }

        private fun isCroppedAtEdge(joint: NormalizedPoint?, child: NormalizedPoint?): Boolean {
            if (joint == null) return false
            val childInside = child != null && child.x in 0.02f..0.98f && child.y < 0.98f
            val nearEdge = joint.y >= JOINT_CROP_EDGE || joint.x <= JOINT_CROP_SIDE_EDGE || joint.x >= 1f - JOINT_CROP_SIDE_EDGE
            return nearEdge && !childInside
        }

        internal fun classifyPlacement(offset: Float?): FramingPlacement {
            if (offset == null) return FramingPlacement.UNKNOWN
            val x = 0.5f + offset
            return when {
                abs(offset) <= 0.10f -> FramingPlacement.CENTERED
                x in 0.27f..0.40f -> FramingPlacement.RULE_OF_THIRDS_LEFT
                x in 0.60f..0.73f -> FramingPlacement.RULE_OF_THIRDS_RIGHT
                offset < 0f -> FramingPlacement.OFF_CENTER_LEFT
                else -> FramingPlacement.OFF_CENTER_RIGHT
            }
        }
    }
}
