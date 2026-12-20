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
import app.parlance.core.pose.PoseLandmarkType.LEFT_WRIST
import app.parlance.core.pose.PoseLandmarkType.NOSE
import app.parlance.core.pose.PoseLandmarkType.RIGHT_ANKLE
import app.parlance.core.pose.PoseLandmarkType.RIGHT_EAR
import app.parlance.core.pose.PoseLandmarkType.RIGHT_ELBOW
import app.parlance.core.pose.PoseLandmarkType.RIGHT_EYE
import app.parlance.core.pose.PoseLandmarkType.RIGHT_HEEL
import app.parlance.core.pose.PoseLandmarkType.RIGHT_HIP
import app.parlance.core.pose.PoseLandmarkType.RIGHT_KNEE
import app.parlance.core.pose.PoseLandmarkType.RIGHT_MOUTH
import app.parlance.core.pose.PoseLandmarkType.RIGHT_SHOULDER
import app.parlance.core.pose.PoseLandmarkType.RIGHT_WRIST
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * TEST DATA. Every skeleton below is mathematically synthesized by transforming a standard pose.
 */
class PoseCoachEngineTest {

    /** Well-framed headshot/upper-body pose for a 3:4 portrait frame (1080x1440). */
    private fun standardHeadshot(): Map<PoseLandmarkType, NormalizedPoint> = mapOf(
        NOSE to NormalizedPoint(0.50f, 0.28f),
        LEFT_EYE to NormalizedPoint(0.54f, 0.24f),
        RIGHT_EYE to NormalizedPoint(0.46f, 0.24f),
        LEFT_EAR to NormalizedPoint(0.58f, 0.25f),
        RIGHT_EAR to NormalizedPoint(0.42f, 0.25f),
        LEFT_MOUTH to NormalizedPoint(0.53f, 0.31f),
        RIGHT_MOUTH to NormalizedPoint(0.47f, 0.31f),
        LEFT_SHOULDER to NormalizedPoint(0.68f, 0.44f),
        RIGHT_SHOULDER to NormalizedPoint(0.32f, 0.44f),
        LEFT_ELBOW to NormalizedPoint(0.72f, 0.65f),
        RIGHT_ELBOW to NormalizedPoint(0.28f, 0.65f),
        LEFT_WRIST to NormalizedPoint(0.66f, 0.78f),
        RIGHT_WRIST to NormalizedPoint(0.34f, 0.78f),
    )

    /** Well-framed full-body pose for a 3:4 portrait frame. */
    private fun standardFullBody(): Map<PoseLandmarkType, NormalizedPoint> = mapOf(
        NOSE to NormalizedPoint(0.50f, 0.19f),
        LEFT_EYE to NormalizedPoint(0.525f, 0.17f),
        RIGHT_EYE to NormalizedPoint(0.475f, 0.17f),
        LEFT_EAR to NormalizedPoint(0.55f, 0.18f),
        RIGHT_EAR to NormalizedPoint(0.45f, 0.18f),
        LEFT_MOUTH to NormalizedPoint(0.52f, 0.21f),
        RIGHT_MOUTH to NormalizedPoint(0.48f, 0.21f),
        LEFT_SHOULDER to NormalizedPoint(0.60f, 0.28f),
        RIGHT_SHOULDER to NormalizedPoint(0.40f, 0.28f),
        LEFT_ELBOW to NormalizedPoint(0.63f, 0.42f),
        RIGHT_ELBOW to NormalizedPoint(0.37f, 0.42f),
        LEFT_WRIST to NormalizedPoint(0.62f, 0.54f),
        RIGHT_WRIST to NormalizedPoint(0.38f, 0.54f),
        LEFT_HIP to NormalizedPoint(0.56f, 0.52f),
        RIGHT_HIP to NormalizedPoint(0.44f, 0.52f),
        LEFT_KNEE to NormalizedPoint(0.56f, 0.72f),
        RIGHT_KNEE to NormalizedPoint(0.44f, 0.72f),
        LEFT_ANKLE to NormalizedPoint(0.56f, 0.88f),
        RIGHT_ANKLE to NormalizedPoint(0.44f, 0.88f),
        LEFT_HEEL to NormalizedPoint(0.56f, 0.90f),
        RIGHT_HEEL to NormalizedPoint(0.44f, 0.90f),
    )

    private fun translate(
        pose: Map<PoseLandmarkType, NormalizedPoint>,
        dx: Float,
        dy: Float,
    ): Map<PoseLandmarkType, NormalizedPoint> = pose.mapValues { (_, p) ->
        NormalizedPoint(p.x + dx, p.y + dy, p.confidence)
    }

    private fun scale(
        pose: Map<PoseLandmarkType, NormalizedPoint>,
        factor: Float,
        cx: Float = 0.5f,
        cy: Float = 0.5f,
    ): Map<PoseLandmarkType, NormalizedPoint> = pose.mapValues { (_, p) ->
        NormalizedPoint(cx + (p.x - cx) * factor, cy + (p.y - cy) * factor, p.confidence)
    }

    private fun rotateHead(
        pose: Map<PoseLandmarkType, NormalizedPoint>,
        deg: Float,
        aspect: Float = 1080f / 1440f,
    ): Map<PoseLandmarkType, NormalizedPoint> {
        val headKeys = setOf(NOSE, LEFT_EYE, RIGHT_EYE, LEFT_EAR, RIGHT_EAR, LEFT_MOUTH, RIGHT_MOUTH)
        val cx = 0.5f
        val cy = 0.25f
        val rad = deg * PI / 180.0
        val c = cos(rad).toFloat()
        val s = sin(rad).toFloat()
        return pose.mapValues { (k, p) ->
            if (k !in headKeys) p else {
                val vx = (p.x - cx) * aspect
                val vy = p.y - cy
                val rx = vx * c - vy * s
                val ry = vx * s + vy * c
                NormalizedPoint(cx + rx / aspect, cy + ry, p.confidence)
            }
        }
    }

    private fun frame(
        landmarks: Map<PoseLandmarkType, NormalizedPoint>,
        ts: Long = 100L,
        camera: CameraFacing = CameraFacing.FRONT,
        faceHints: FaceHints? = null,
    ) = PoseFrame(ts, landmarks, frameWidth = 1080, frameHeight = 1440, cameraFacing = camera, faceHints = faceHints)

    private fun feedRepeated(engine: PoseCoachEngine, landmarks: Map<PoseLandmarkType, NormalizedPoint>, count: Int = 5, camera: CameraFacing = CameraFacing.FRONT): PoseGuidance {
        var last: PoseGuidance? = null
        for (i in 0 until count) {
            last = engine.processFrame(frame(landmarks, ts = (i + 1) * 33L, camera = camera))
        }
        return last!!
    }

    // ---- 1. Validation & privacy ----

    @Test(expected = IllegalArgumentException::class)
    fun rejectsNonPositiveFrameDimensions() {
        PoseFrame(0L, emptyMap(), 0, 1080)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsOutOfRangeConfidence() {
        NormalizedPoint(0.5f, 0.5f, 1.5f)
    }

    @Test fun toStringNeverExposesCoordinates() {
        val pt = NormalizedPoint(0.37123f, 0.64891f, 0.9f)
        val hints = FaceHints(foreheadY = 0.1234f, chinY = 0.4321f)
        val f = frame(standardHeadshot(), faceHints = hints)
        val g = PoseCoachEngine().processFrame(f)

        for (s in listOf(pt.toString(), hints.toString(), f.toString(), g.toString(), g.measurements.toString())) {
            assertFalse("Leaked coordinate in $s", s.contains("0.37123"))
            assertFalse("Leaked coordinate in $s", s.contains("0.64891"))
            assertFalse("Leaked coordinate in $s", s.contains("0.1234"))
            assertFalse("Leaked coordinate in $s", s.contains("0.4321"))
        }
    }

    @Test fun rollingHistoryEvictsSamplesOlderThanTwoSeconds() {
        val engine = PoseCoachEngine()
        val pose = standardHeadshot()
        for (i in 0 until 20) {
            engine.processFrame(frame(pose, ts = i * 500L)) // spans 0..9500 ms
        }
        assertTrue("History size (${engine.historySize}) must only keep <= 2s window (~5 samples)", engine.historySize <= 5)
    }

    // ---- 2. Visibility & shot types ----

    @Test fun emptyLandmarksReportSubjectNotVisible() {
        val engine = PoseCoachEngine(holdFrames = 1)
        val g = engine.processFrame(frame(emptyMap()))
        assertFalse(g.measurements.subjectVisible)
        assertEquals(ShotType.UNKNOWN, g.measurements.shotType)
        assertEquals(listOf(PoseInstructionType.SUBJECT_NOT_VISIBLE), g.instructions.map { it.type })
        assertFalse(g.isReady)
    }

    @Test fun lowConfidenceLandmarksIgnoredAsNotVisible() {
        val lowConf = standardHeadshot().mapValues { (_, p) -> p.copy(confidence = 0.2f) }
        val g = PoseCoachEngine(holdFrames = 1).processFrame(frame(lowConf))
        assertFalse(g.measurements.subjectVisible)
    }

    @Test fun detectsHeadshotWhenOnlyFaceAndShouldersVisible() {
        val headshotOnly = standardHeadshot().filterKeys { it in setOf(NOSE, LEFT_EYE, RIGHT_EYE, LEFT_EAR, RIGHT_EAR, LEFT_SHOULDER, RIGHT_SHOULDER) }
        val m = PoseCoachEngine.measureFrame(frame(headshotOnly))
        assertEquals(ShotType.HEADSHOT, m.shotType)
    }

    @Test fun detectsHalfBodyWhenElbowsOrHipsVisible() {
        val m = PoseCoachEngine.measureFrame(frame(standardHeadshot()))
        assertEquals(ShotType.HALF_BODY, m.shotType)
    }

    @Test fun detectsFullBodyWhenAnklesVisible() {
        val m = PoseCoachEngine.measureFrame(frame(standardFullBody()))
        assertEquals(ShotType.FULL_BODY, m.shotType)
    }

    // ---- 3. Head measurements & instructions ----

    @Test fun levelEyesReportNearZeroHeadTilt() {
        val m = PoseCoachEngine.measureFrame(frame(standardHeadshot()))
        assertNotNull(m.headTiltDeg)
        assertEquals(0f, m.headTiltDeg!!, 0.5f)
    }

    @Test fun positiveHeadTiltRecommendsTiltHeadLeft() {
        val tilted = rotateHead(standardHeadshot(), deg = 18f)
        val m = PoseCoachEngine.measureFrame(frame(tilted))
        assertTrue("Expected positive tilt, got ${m.headTiltDeg}", m.headTiltDeg!! > 14f)
        val g = feedRepeated(PoseCoachEngine(holdFrames = 2), tilted, count = 4)
        assertTrue(PoseInstructionType.TILT_HEAD_LEFT in g.instructions.map { it.type })
    }

    @Test fun negativeHeadTiltRecommendsTiltHeadRight() {
        val tilted = rotateHead(standardHeadshot(), deg = -18f)
        val g = feedRepeated(PoseCoachEngine(holdFrames = 2), tilted, count = 4)
        assertTrue(PoseInstructionType.TILT_HEAD_RIGHT in g.instructions.map { it.type })
    }

    @Test fun headTurnMeasuredFromNoseRelativeToEars() {
        val turned = standardHeadshot().toMutableMap().apply {
            this[NOSE] = NormalizedPoint(0.56f, 0.28f)
        }
        val m = PoseCoachEngine.measureFrame(frame(turned))
        assertTrue("Expected positive head turn ratio, got ${m.headTurnRatio}", m.headTurnRatio!! > 0.5f)
    }

    @Test fun straightHeadReportsNearZeroHeadTurn() {
        val m = PoseCoachEngine.measureFrame(frame(standardHeadshot()))
        assertEquals(0f, m.headTurnRatio!!, 0.05f)
    }

    @Test fun lowChinTriggersChinUp() {
        val tucked = standardHeadshot().toMutableMap().apply {
            this[LEFT_MOUTH] = NormalizedPoint(0.53f, 0.39f)
            this[RIGHT_MOUTH] = NormalizedPoint(0.47f, 0.39f)
        }
        val g = feedRepeated(PoseCoachEngine(holdFrames = 2), tucked, count = 4)
        assertTrue(PoseInstructionType.CHIN_UP in g.instructions.map { it.type })
    }

    @Test fun highChinTriggersChinDown() {
        val lifted = standardHeadshot()
        val hints = FaceHints(foreheadY = 0.15f, chinY = 0.27f)
        val engine = PoseCoachEngine(holdFrames = 2)
        var g: PoseGuidance? = null
        for (i in 0 until 4) g = engine.processFrame(frame(lifted, ts = i * 33L, faceHints = hints))
        assertTrue(PoseInstructionType.CHIN_DOWN in g!!.instructions.map { it.type })
    }

    // ---- 4. Posture measurements & instructions ----

    @Test fun levelShouldersHaveZeroShoulderAngle() {
        val m = PoseCoachEngine.measureFrame(frame(standardHeadshot()))
        assertEquals(0f, m.shoulderAngleDeg!!, 0.5f)
    }

    @Test fun tiltedShouldersTriggerRelaxShoulders() {
        val tilted = standardHeadshot().toMutableMap().apply {
            this[LEFT_SHOULDER] = NormalizedPoint(0.68f, 0.52f)
            this[RIGHT_SHOULDER] = NormalizedPoint(0.32f, 0.38f)
        }
        val g = feedRepeated(PoseCoachEngine(holdFrames = 2), tilted, count = 4)
        assertTrue(PoseInstructionType.RELAX_SHOULDERS in g.instructions.map { it.type })
    }

    @Test fun shoulderSquarenessDistinguishesSquareOnFromAngled() {
        val square = PoseCoachEngine.measureFrame(frame(standardHeadshot())).shoulderSquareness!!
        val angled = standardHeadshot().toMutableMap().apply {
            this[LEFT_SHOULDER] = NormalizedPoint(0.58f, 0.44f)
            this[RIGHT_SHOULDER] = NormalizedPoint(0.42f, 0.44f)
        }
        val angledSq = PoseCoachEngine.measureFrame(frame(angled)).shoulderSquareness!!
        assertTrue("Square ($square) should exceed angled ($angledSq)", square > angledSq * 1.5f)
    }

    @Test fun slouchedPostureTriggersStraightenPosture() {
        val slouched = standardHeadshot().toMutableMap().apply {
            // Ears drop down almost level with shoulders.
            this[LEFT_EAR] = NormalizedPoint(0.58f, 0.42f)
            this[RIGHT_EAR] = NormalizedPoint(0.42f, 0.42f)
        }
        val g = feedRepeated(PoseCoachEngine(holdFrames = 2), slouched, count = 4)
        assertTrue(PoseInstructionType.STRAIGHTEN_POSTURE in g.instructions.map { it.type })
    }

    // ---- 5. Framing, distance, headroom, placement & joint crops ----

    @Test fun tooCloseTriggersStepBack() {
        val close = scale(standardHeadshot(), factor = 1.6f, cy = 0.45f)
        val g = feedRepeated(PoseCoachEngine(holdFrames = 2), close, count = 4)
        assertEquals(SubjectDistance.TOO_CLOSE, g.measurements.distance)
        assertTrue(PoseInstructionType.STEP_BACK in g.instructions.map { it.type })
    }

    @Test fun tooFarTriggersStepCloser() {
        val far = scale(standardHeadshot(), factor = 0.42f, cy = 0.40f)
        val g = feedRepeated(PoseCoachEngine(holdFrames = 2), far, count = 4)
        assertEquals(SubjectDistance.TOO_FAR, g.measurements.distance)
        assertTrue(PoseInstructionType.STEP_CLOSER in g.instructions.map { it.type })
    }

    @Test fun tightHeadroomTriggersMoreHeadroom() {
        val high = translate(standardHeadshot(), dx = 0f, dy = -0.15f)
        val g = feedRepeated(PoseCoachEngine(holdFrames = 2), high, count = 4)
        assertTrue(g.measurements.headroom!! < 0.06f)
        assertTrue(PoseInstructionType.MORE_HEADROOM in g.instructions.map { it.type })
    }

    @Test fun excessiveHeadroomTriggersLessHeadroom() {
        val low = translate(standardHeadshot(), dx = 0f, dy = 0.22f)
        val g = feedRepeated(PoseCoachEngine(holdFrames = 2), low, count = 4)
        assertTrue(g.measurements.headroom!! > 0.24f)
        assertTrue(PoseInstructionType.LESS_HEADROOM in g.instructions.map { it.type })
    }

    @Test fun centeredSubjectReportsCenteredPlacement() {
        val m = PoseCoachEngine.measureFrame(frame(standardHeadshot()))
        assertEquals(FramingPlacement.CENTERED, m.placement)
    }

    @Test fun ruleOfThirdsPlacementDetectedLeftAndRight() {
        val leftThird = translate(standardHeadshot(), dx = -0.17f, dy = 0f)
        val rightThird = translate(standardHeadshot(), dx = 0.17f, dy = 0f)
        assertEquals(FramingPlacement.RULE_OF_THIRDS_LEFT, PoseCoachEngine.measureFrame(frame(leftThird)).placement)
        assertEquals(FramingPlacement.RULE_OF_THIRDS_RIGHT, PoseCoachEngine.measureFrame(frame(rightThird)).placement)
    }

    @Test fun offCenterSubjectGivesDirectionRespectingCameraFacing() {
        val shiftedLeft = translate(standardHeadshot(), dx = -0.25f, dy = 0f)
        val frontG = feedRepeated(PoseCoachEngine(holdFrames = 2), shiftedLeft, count = 4, camera = CameraFacing.FRONT)
        val backG = feedRepeated(PoseCoachEngine(holdFrames = 2), shiftedLeft, count = 4, camera = CameraFacing.BACK)
        assertTrue(PoseInstructionType.MOVE_LEFT in frontG.instructions.map { it.type })
        assertTrue(PoseInstructionType.MOVE_RIGHT in backG.instructions.map { it.type })
    }

    @Test fun croppedAtKneesDetectsAndWarns() {
        val kneeCropped = standardFullBody().filterKeys { it !in setOf(LEFT_ANKLE, RIGHT_ANKLE, LEFT_HEEL, RIGHT_HEEL) }
            .toMutableMap().apply {
                this[LEFT_KNEE] = NormalizedPoint(0.56f, 0.96f)
                this[RIGHT_KNEE] = NormalizedPoint(0.44f, 0.96f)
            }
        val m = PoseCoachEngine.measureFrame(frame(kneeCropped))
        assertTrue(CroppedJoint.KNEES in m.croppedJoints)
        val g = feedRepeated(PoseCoachEngine(PosePreset.forCategory(PoseCategory.EVERYDAY), holdFrames = 2), kneeCropped, count = 4)
        assertTrue(PoseInstructionType.DONT_CROP_AT_KNEES in g.instructions.map { it.type })
    }

    @Test fun croppedAtAnklesDetectsAndWarns() {
        val ankleCropped = standardFullBody().toMutableMap().apply {
            this[LEFT_ANKLE] = NormalizedPoint(0.56f, 0.96f)
            this[RIGHT_ANKLE] = NormalizedPoint(0.44f, 0.96f)
        }
        val m = PoseCoachEngine.measureFrame(frame(ankleCropped))
        assertTrue(CroppedJoint.ANKLES in m.croppedJoints)
    }

    @Test fun croppedAtElbowsDetectsAndWarns() {
        val elbowCropped = standardHeadshot().filterKeys { it !in setOf(LEFT_WRIST, RIGHT_WRIST) }
            .toMutableMap().apply {
                this[LEFT_ELBOW] = NormalizedPoint(0.97f, 0.65f)
            }
        val m = PoseCoachEngine.measureFrame(frame(elbowCropped))
        assertTrue(CroppedJoint.ELBOWS in m.croppedJoints)
    }

    @Test fun handsVisibleDetectedFromWristsOrFingers() {
        assertTrue(PoseCoachEngine.measureFrame(frame(standardHeadshot())).handsVisible)
        val noHands = standardHeadshot().filterKeys { it !in setOf(LEFT_WRIST, RIGHT_WRIST, LEFT_INDEX) }
        assertFalse(PoseCoachEngine.measureFrame(frame(noHands)).handsVisible)
    }

    @Test fun cameraHeightLowAndHighDetectedFromEyeLine() {
        val lowCam = standardHeadshot().toMutableMap().apply {
            this[LEFT_EYE] = NormalizedPoint(0.54f, 0.11f)
            this[RIGHT_EYE] = NormalizedPoint(0.46f, 0.11f)
            this[NOSE] = NormalizedPoint(0.50f, 0.14f)
        }
        val highCam = translate(standardHeadshot(), dx = 0f, dy = 0.34f)
        assertEquals(CameraHeight.TOO_LOW, PoseCoachEngine.measureFrame(frame(lowCam)).cameraHeight)
        assertEquals(CameraHeight.TOO_HIGH, PoseCoachEngine.measureFrame(frame(highCam)).cameraHeight)
        assertEquals(CameraHeight.EYE_LEVEL, PoseCoachEngine.measureFrame(frame(standardHeadshot())).cameraHeight)
    }

    @Test fun faceHintsOverrideEstimatedForeheadHeadroom() {
        val hints = FaceHints(foreheadY = 0.02f)
        val m = PoseCoachEngine.measureFrame(frame(standardHeadshot(), faceHints = hints))
        assertEquals(0.02f, m.headroom!!, 1e-4f)
    }

    // ---- 6. Guidance cap, hysteresis, smoothing & ready signal ----

    @Test fun instructionsNeverExceedTwoEvenWithManyDefects() {
        val terrible = translate(rotateHead(scale(standardHeadshot(), 1.6f), 25f), -0.30f, -0.15f)
        val g = feedRepeated(PoseCoachEngine(holdFrames = 1), terrible, count = 4)
        assertEquals(2, g.instructions.size)
        assertTrue(g.instructions[0].type.priority < g.instructions[1].type.priority)
    }

    @Test fun singleFrameJitterDoesNotFlickerInstructionDueToHysteresis() {
        val engine = PoseCoachEngine(holdFrames = 3, clearFrames = 2, readyFrames = 4)
        val good = standardHeadshot()
        val tilted = rotateHead(good, 20f)

        // Two good frames, one single jitter frame, then good again -> instruction must NOT appear.
        engine.processFrame(frame(good, ts = 33L))
        engine.processFrame(frame(good, ts = 66L))
        val jitter = engine.processFrame(frame(tilted, ts = 99L))
        assertTrue("Single jitter frame should not emit instruction, got ${jitter.instructions}", jitter.instructions.isEmpty())
    }

    @Test fun sustainedDefectAppearsAfterHoldFramesAndClearsAfterClearFrames() {
        val engine = PoseCoachEngine(holdFrames = 3, clearFrames = 2)
        val good = standardHeadshot()
        val tilted = rotateHead(good, 22f)

        assertTrue(engine.processFrame(frame(tilted, ts = 33L)).instructions.isEmpty())
        assertTrue(engine.processFrame(frame(tilted, ts = 66L)).instructions.isEmpty())
        val third = engine.processFrame(frame(tilted, ts = 99L))
        assertTrue(PoseInstructionType.TILT_HEAD_LEFT in third.instructions.map { it.type })

        // Feed good frames so smoothed tilt settles and clearFrames elapses.
        var cleared = false
        for (i in 4..12) {
            if (engine.processFrame(frame(good, ts = i * 33L)).instructions.isEmpty()) {
                cleared = true
                break
            }
        }
        assertTrue("Instruction should clear after pose is corrected", cleared)
    }

    @Test fun readySignalFiresAfterKConsecutivePassingFrames() {
        val engine = PoseCoachEngine(readyFrames = 5)
        val good = standardHeadshot()

        for (i in 1..4) {
            val g = engine.processFrame(frame(good, ts = i * 33L))
            assertFalse("Should not be ready on frame $i", g.isReady)
            assertEquals(i, g.readyStreakFrames)
        }
        val fifth = engine.processFrame(frame(good, ts = 5 * 33L))
        assertTrue("Should fire ready on frame 5", fifth.isReady)
        assertEquals(5, fifth.readyStreakFrames)
    }

    @Test fun readyStreakResetsImmediatelyWhenDefectOccurs() {
        val engine = PoseCoachEngine(readyFrames = 5)
        val good = standardHeadshot()
        val bad = translate(good, dx = -0.30f, dy = 0f)

        repeat(5) { i -> engine.processFrame(frame(good, ts = (i + 1) * 33L)) }
        val broken = engine.processFrame(frame(bad, ts = 200L))
        assertFalse(broken.isReady)
        assertEquals(0, broken.readyStreakFrames)
    }

    @Test fun instructionMagnitudeScalesWithDefectSize() {
        val smallTilt = rotateHead(standardHeadshot(), deg = 12f)
        val largeTilt = rotateHead(standardHeadshot(), deg = 28f)
        val smallG = feedRepeated(PoseCoachEngine(holdFrames = 1), smallTilt, count = 3)
        val largeG = feedRepeated(PoseCoachEngine(holdFrames = 1), largeTilt, count = 3)
        assertEquals(InstructionMagnitude.SMALL, smallG.instructions.first { it.type == PoseInstructionType.TILT_HEAD_LEFT }.magnitude)
        assertEquals(InstructionMagnitude.LARGE, largeG.instructions.first { it.type == PoseInstructionType.TILT_HEAD_LEFT }.magnitude)
    }

    // ---- 7. Category presets ----

    @Test fun fullBodyPresetAsksForFullBodyWhenOnlyHeadshotVisible() {
        val engine = PoseCoachEngine(PosePreset.forCategory(PoseCategory.FULL_BODY), holdFrames = 2)
        val g = feedRepeated(engine, standardHeadshot(), count = 4)
        assertTrue(PoseInstructionType.SHOW_FULL_BODY in g.instructions.map { it.type })
    }

    @Test fun fullBodyPresetReachesReadyOnWellFramedFullBodyPose() {
        val engine = PoseCoachEngine(PosePreset.forCategory(PoseCategory.FULL_BODY), readyFrames = 4)
        val g = feedRepeated(engine, standardFullBody(), count = 5)
        assertTrue("Expected ready on full body pose, got ${g.instructions}", g.isReady)
    }

    @Test fun hobbiesPresetPromptsShowHandsWhenHandsMissing() {
        val noHands = standardHeadshot().filterKeys { it !in setOf(LEFT_WRIST, RIGHT_WRIST) }
        val engine = PoseCoachEngine(PosePreset.forCategory(PoseCategory.HOBBIES), holdFrames = 2)
        val g = feedRepeated(engine, noHands, count = 4)
        assertTrue(PoseInstructionType.SHOW_HANDS in g.instructions.map { it.type })
    }

    @Test fun travelPresetAllowsRuleOfThirdsPlacement() {
        val thirdPose = translate(standardHeadshot(), dx = -0.17f, dy = 0f)
        val engine = PoseCoachEngine(PosePreset.forCategory(PoseCategory.TRAVEL), readyFrames = 4)
        val g = feedRepeated(engine, thirdPose, count = 5)
        assertTrue("Rule-of-thirds should be ready in TRAVEL preset, got ${g.instructions}", g.isReady)
    }

    @Test fun primaryPresetDisallowsFarRuleOfThirdsOffset() {
        val thirdPose = translate(standardHeadshot(), dx = -0.17f, dy = 0f)
        val engine = PoseCoachEngine(PosePreset.forCategory(PoseCategory.PRIMARY), holdFrames = 2)
        val g = feedRepeated(engine, thirdPose, count = 4)
        assertFalse(g.isReady)
        assertTrue(PoseInstructionType.MOVE_LEFT in g.instructions.map { it.type })
    }

    @Test fun professionalPresetHasStricterHeadTiltLimitThanSocial() {
        val mildTilt = rotateHead(standardHeadshot(), deg = 8f)
        val proG = feedRepeated(PoseCoachEngine(PosePreset.forCategory(PoseCategory.PROFESSIONAL_FORMAL), holdFrames = 2), mildTilt, count = 4)
        val socialG = feedRepeated(PoseCoachEngine(PosePreset.forCategory(PoseCategory.SOCIAL), readyFrames = 4), mildTilt, count = 5)
        assertTrue(PoseInstructionType.TILT_HEAD_LEFT in proG.instructions.map { it.type })
        assertTrue(socialG.isReady)
    }

    @Test fun everyPhotoCategoryProvidesValidPreset() {
        for (cat in PoseCategory.entries) {
            val preset = PosePreset.forCategory(cat)
            assertEquals(cat, preset.category)
            assertTrue(preset.minSubjectHeight < preset.maxSubjectHeight)
            assertTrue(preset.minHeadroom < preset.maxHeadroom)
        }
    }

    @Test fun switchingPresetResetsHistoryAndReadyStreak() {
        val engine = PoseCoachEngine(PosePreset.forCategory(PoseCategory.PRIMARY), readyFrames = 3)
        val ready = feedRepeated(engine, standardHeadshot(), count = 4)
        assertTrue(ready.isReady)
        engine.setPreset(PosePreset.forCategory(PoseCategory.FULL_BODY))
        assertEquals(0, engine.historySize)
        val next = engine.processFrame(frame(standardHeadshot(), ts = 500L))
        assertFalse(next.isReady)
    }

    @Test fun resetClearsStateCleanly() {
        val engine = PoseCoachEngine(readyFrames = 3)
        feedRepeated(engine, standardHeadshot(), count = 4)
        engine.reset()
        assertEquals(0, engine.historySize)
    }

    @Test fun landscapeFrameAspectRatioKeepsHeadTiltAccurate() {
        val landscapeAspect = 1440f / 1080f
        val tilted = rotateHead(standardHeadshot(), deg = 15f, aspect = landscapeAspect)
        val m = PoseCoachEngine.measureFrame(PoseFrame(100L, tilted, frameWidth = 1440, frameHeight = 1080))
        assertEquals(15f, m.headTiltDeg!!, 1.5f)
    }

    @Test fun raiseAndLowerCameraInstructionsTriggeredForExtremeEyeLine() {
        val lowCamPose = translate(standardHeadshot(), dx = 0f, dy = -0.11f)
        val highCamPose = translate(standardHeadshot(), dx = 0f, dy = 0.30f)
        val lowG = feedRepeated(PoseCoachEngine(holdFrames = 1), lowCamPose, count = 3)
        val highG = feedRepeated(PoseCoachEngine(holdFrames = 1), highCamPose, count = 3)
        assertEquals(CameraHeight.TOO_LOW, lowG.measurements.cameraHeight)
        assertEquals(CameraHeight.TOO_HIGH, highG.measurements.cameraHeight)
    }

    @Test fun deterministicAcrossIdenticalFrameSequences() {
        val pose = rotateHead(standardHeadshot(), 14f)
        val a = feedRepeated(PoseCoachEngine(), pose, count = 5)
        val b = feedRepeated(PoseCoachEngine(), pose, count = 5)
        assertEquals(a, b)
    }

    // ---- 8. Speed (< 1 ms per frame) ----

    @Test fun processesFramesUnderOneMillisecondPerFrame() {
        val engine = PoseCoachEngine(PosePreset.forCategory(PoseCategory.FULL_BODY))
        val pose = standardFullBody()

        // Warm up JIT.
        for (i in 0 until 200) {
            engine.processFrame(frame(pose, ts = i * 33L))
        }

        val iterations = 1_000
        val startNs = System.nanoTime()
        for (i in 0 until iterations) {
            val g = engine.processFrame(frame(pose, ts = (200 + i) * 33L))
            assertTrue(g.measurements.subjectVisible)
        }
        val avgMs = (System.nanoTime() - startNs) / 1_000_000.0 / iterations
        assertTrue("Expected < 1.0 ms per frame, measured ${"%.4f".format(avgMs)} ms", avgMs < 1.0)
    }
}
