package app.parlance.core.pose

/**
 * 33 body landmarks matching ML Kit Pose Detection naming.
 */
enum class PoseLandmarkType {
    NOSE,
    LEFT_EYE_INNER,
    LEFT_EYE,
    LEFT_EYE_OUTER,
    RIGHT_EYE_INNER,
    RIGHT_EYE,
    RIGHT_EYE_OUTER,
    LEFT_EAR,
    RIGHT_EAR,
    LEFT_MOUTH,
    RIGHT_MOUTH,
    LEFT_SHOULDER,
    RIGHT_SHOULDER,
    LEFT_ELBOW,
    RIGHT_ELBOW,
    LEFT_WRIST,
    RIGHT_WRIST,
    LEFT_PINKY,
    RIGHT_PINKY,
    LEFT_INDEX,
    RIGHT_INDEX,
    LEFT_THUMB,
    RIGHT_THUMB,
    LEFT_HIP,
    RIGHT_HIP,
    LEFT_KNEE,
    RIGHT_KNEE,
    LEFT_ANKLE,
    RIGHT_ANKLE,
    LEFT_HEEL,
    RIGHT_HEEL,
    LEFT_FOOT_INDEX,
    RIGHT_FOOT_INDEX,
}

enum class CameraFacing { FRONT, BACK }

/**
 * Normalized 2D point in image space (x: 0 left .. 1 right, y: 0 top .. 1 bottom).
 * [toString] omits coordinates.
 */
data class NormalizedPoint(
    val x: Float,
    val y: Float,
    val confidence: Float = 1f,
) {
    init {
        require(x.isFinite() && y.isFinite()) { "Point coordinates must be finite." }
        require(confidence.isFinite() && confidence in 0f..1f) { "Confidence must be in 0..1." }
    }

    override fun toString(): String = "NormalizedPoint(visible=${confidence >= 0.5f})"
}

/**
 * Optional face-boundary hints supplied alongside pose landmarks. [toString] omits coordinates.
 */
data class FaceHints(
    val foreheadY: Float? = null,
    val chinY: Float? = null,
    val leftX: Float? = null,
    val rightX: Float? = null,
) {
    override fun toString(): String = "FaceHints(hasForehead=${foreheadY != null}, hasChin=${chinY != null})"
}

/**
 * One transient camera frame of pose landmarks. Nothing is persisted; [toString] omits coordinates.
 */
data class PoseFrame(
    val timestampMs: Long,
    val landmarks: Map<PoseLandmarkType, NormalizedPoint>,
    val frameWidth: Int,
    val frameHeight: Int,
    val cameraFacing: CameraFacing = CameraFacing.FRONT,
    val faceHints: FaceHints? = null,
) {
    init {
        require(frameWidth > 0 && frameHeight > 0) { "Frame dimensions must be positive." }
    }

    override fun toString(): String =
        "PoseFrame(landmarks=${landmarks.size}, camera=$cameraFacing, hasFaceHints=${faceHints != null})"
}

enum class ShotType { HEADSHOT, HALF_BODY, FULL_BODY, UNKNOWN }
enum class FramingPlacement { CENTERED, RULE_OF_THIRDS_LEFT, RULE_OF_THIRDS_RIGHT, OFF_CENTER_LEFT, OFF_CENTER_RIGHT, UNKNOWN }
enum class CameraHeight { TOO_LOW, EYE_LEVEL, TOO_HIGH, UNKNOWN }
enum class SubjectDistance { TOO_CLOSE, IDEAL, TOO_FAR, UNKNOWN }
enum class CroppedJoint { KNEES, ELBOWS, ANKLES }

/**
 * Derived geometric measurements for one frame (angles, ratios and enums — never raw coordinates).
 */
data class PoseMeasurements(
    val subjectVisible: Boolean,
    val headTiltDeg: Float?,
    val headTurnRatio: Float?,
    val chinHeightRatio: Float?,
    val shoulderAngleDeg: Float?,
    val shoulderSquareness: Float?,
    val slouchRatio: Float?,
    val headroom: Float?,
    val subjectHeightRatio: Float,
    val horizontalOffset: Float?,
    val placement: FramingPlacement,
    val croppedJoints: Set<CroppedJoint>,
    val handsVisible: Boolean,
    val cameraHeight: CameraHeight,
    val distance: SubjectDistance,
    val shotType: ShotType,
) {
    override fun toString(): String =
        "PoseMeasurements(visible=$subjectVisible, shotType=$shotType, distance=$distance, placement=$placement, cropped=${croppedJoints.size})"
}

enum class InstructionMagnitude { SMALL, MEDIUM, LARGE }

enum class PoseInstructionType(val priority: Int) {
    SUBJECT_NOT_VISIBLE(0),
    SHOW_FULL_BODY(1),
    STEP_BACK(2),
    STEP_CLOSER(3),
    MORE_HEADROOM(4),
    LESS_HEADROOM(5),
    DONT_CROP_AT_KNEES(6),
    DONT_CROP_AT_ANKLES(7),
    DONT_CROP_AT_ELBOWS(8),
    MOVE_LEFT(9),
    MOVE_RIGHT(10),
    RAISE_CAMERA(11),
    LOWER_CAMERA(12),
    STRAIGHTEN_POSTURE(13),
    RELAX_SHOULDERS(14),
    TILT_HEAD_LEFT(15),
    TILT_HEAD_RIGHT(16),
    CHIN_UP(17),
    CHIN_DOWN(18),
    SHOW_HANDS(19),
}

data class PoseInstruction(
    val type: PoseInstructionType,
    val magnitude: InstructionMagnitude,
)

/**
 * Category presets matching §14 photo library categories, each with its own framing targets.
 */
enum class PoseCategory {
    PRIMARY,
    EVERYDAY,
    FULL_BODY,
    HOBBIES,
    TRAVEL,
    SPORTS_FITNESS,
    PETS,
    OUTDOORS,
    PROFESSIONAL_FORMAL,
    SOCIAL,
    VIBE,
    CUSTOM,
}

data class PosePreset(
    val category: PoseCategory,
    val preferredShotType: ShotType? = null,
    val minSubjectHeight: Float = 0.35f,
    val maxSubjectHeight: Float = 0.88f,
    val minHeadroom: Float = 0.05f,
    val maxHeadroom: Float = 0.28f,
    val allowRuleOfThirds: Boolean = true,
    val maxHorizontalOffset: Float = 0.22f,
    val maxHeadTiltDeg: Float = 10f,
    val maxShoulderAngleDeg: Float = 8f,
    val minSlouchRatio: Float = 0.55f,
    val minEyeLineY: Float = 0.16f,
    val maxEyeLineY: Float = 0.52f,
    val requireHandsVisible: Boolean = false,
) {
    companion object {
        fun forCategory(category: PoseCategory): PosePreset = when (category) {
            PoseCategory.PRIMARY -> PosePreset(
                category = category,
                preferredShotType = ShotType.HEADSHOT,
                minSubjectHeight = 0.38f,
                maxSubjectHeight = 0.85f,
                minHeadroom = 0.06f,
                maxHeadroom = 0.24f,
                allowRuleOfThirds = false,
                maxHorizontalOffset = 0.14f,
                maxHeadTiltDeg = 9f,
                maxShoulderAngleDeg = 7f,
            )
            PoseCategory.FULL_BODY -> PosePreset(
                category = category,
                preferredShotType = ShotType.FULL_BODY,
                minSubjectHeight = 0.58f,
                maxSubjectHeight = 0.92f,
                minHeadroom = 0.04f,
                maxHeadroom = 0.22f,
                allowRuleOfThirds = true,
                maxHorizontalOffset = 0.22f,
                minEyeLineY = 0.10f,
                maxEyeLineY = 0.38f,
            )
            PoseCategory.PROFESSIONAL_FORMAL -> PosePreset(
                category = category,
                preferredShotType = ShotType.HEADSHOT,
                minSubjectHeight = 0.38f,
                maxSubjectHeight = 0.82f,
                minHeadroom = 0.06f,
                maxHeadroom = 0.22f,
                allowRuleOfThirds = false,
                maxHorizontalOffset = 0.12f,
                maxHeadTiltDeg = 6f,
                maxShoulderAngleDeg = 5f,
                minSlouchRatio = 0.62f,
            )
            PoseCategory.SOCIAL, PoseCategory.TRAVEL, PoseCategory.OUTDOORS -> PosePreset(
                category = category,
                preferredShotType = null,
                minSubjectHeight = 0.30f,
                maxSubjectHeight = 0.90f,
                minHeadroom = 0.04f,
                maxHeadroom = 0.34f,
                allowRuleOfThirds = true,
                maxHorizontalOffset = 0.26f,
                maxHeadTiltDeg = 12f,
            )
            PoseCategory.HOBBIES, PoseCategory.SPORTS_FITNESS -> PosePreset(
                category = category,
                preferredShotType = null,
                minSubjectHeight = 0.35f,
                maxSubjectHeight = 0.90f,
                minHeadroom = 0.04f,
                maxHeadroom = 0.30f,
                allowRuleOfThirds = true,
                maxHorizontalOffset = 0.24f,
                requireHandsVisible = true,
            )
            PoseCategory.EVERYDAY, PoseCategory.PETS, PoseCategory.VIBE, PoseCategory.CUSTOM -> PosePreset(
                category = category,
            )
        }
    }
}

/**
 * Output for one camera frame: measurements, at most 2 smoothed instructions, and ready signal.
 */
data class PoseGuidance(
    val measurements: PoseMeasurements,
    val instructions: List<PoseInstruction>,
    val isReady: Boolean,
    val readyStreakFrames: Int,
) {
    override fun toString(): String =
        "PoseGuidance(instructions=${instructions.size}, isReady=$isReady, readyStreakFrames=$readyStreakFrames)"
}
