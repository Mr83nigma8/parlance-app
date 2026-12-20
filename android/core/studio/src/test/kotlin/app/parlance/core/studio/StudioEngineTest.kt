package app.parlance.core.studio

import kotlin.math.abs
import kotlin.random.Random
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * TEST DATA. Every test image below is synthetically generated; no real photos are used.
 */
class StudioEngineTest {

    private fun rgb(r: Int, g: Int, b: Int, a: Int = 255): Int =
        ((a and 0xFF) shl 24) or ((r and 0xFF) shl 16) or ((g and 0xFF) shl 8) or (b and 0xFF)

    private fun solid(w: Int, h: Int, r: Int, g: Int, b: Int, a: Int = 255): StudioImage =
        StudioImage(w, h, IntArray(w * h) { rgb(r, g, b, a) })

    private fun gradient(w: Int, h: Int): StudioImage {
        val px = IntArray(w * h)
        for (y in 0 until h) {
            val row = y * w
            val g = (y * 255) / maxOf(1, h - 1)
            for (x in 0 until w) {
                val r = (x * 255) / maxOf(1, w - 1)
                val b = ((x + y) * 127) / maxOf(1, w + h - 2) + 40
                px[row + x] = rgb(r, g, b)
            }
        }
        return StudioImage(w, h, px)
    }

    private fun meanRgb(img: StudioImage): Triple<Double, Double, Double> {
        var r = 0.0
        var g = 0.0
        var b = 0.0
        for (p in img.pixels) {
            r += (p ushr 16) and 0xFF
            g += (p ushr 8) and 0xFF
            b += p and 0xFF
        }
        val n = img.pixels.size.toDouble()
        return Triple(r / n, g / n, b / n)
    }

    private fun meanLuma(img: StudioImage): Double {
        val (r, g, b) = meanRgb(img)
        return 0.2126 * r + 0.7152 * g + 0.0722 * b
    }

    // ---- 1. Validation & privacy ----

    @Test(expected = IllegalArgumentException::class)
    fun rejectsNonPositiveImageSize() {
        StudioImage(0, 10, IntArray(0))
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsMismatchedPixelBuffer() {
        StudioImage(4, 4, IntArray(15))
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsExposureOutOfRange() {
        EditStack(exposureEv = 2.5f)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsContrastOutOfRange() {
        EditStack(contrast = -1.5f)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsSharpnessBelowZero() {
        EditStack(sharpness = -0.1f)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsStraightenBeyondFifteenDegrees() {
        EditStack(straightenDeg = 20f)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsRotationTurnsOutsideZeroToThree() {
        EditStack(rotationTurns = 4)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsInvertedCropRect() {
        CropRect(left = 0.6f, top = 0.1f, right = 0.4f, bottom = 0.9f)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsIntensityAboveOne() {
        EditStack(intensity = 1.2f)
    }

    @Test fun studioImageToStringOmitsPixels() {
        val img = solid(16, 12, 11, 22, 33)
        assertEquals("StudioImage(width=16, height=12)", img.toString())
    }

    @Test fun identityPreservationExcludesWarpOrReshapeAdjustments() {
        val forbidden = listOf("warp", "liquify", "slim", "reshape", "skin", "face", "beauty", "nose", "jaw")
        for (kind in AdjustmentKind.entries) {
            for (word in forbidden) {
                assertFalse("AdjustmentKind $kind must not contain $word", kind.name.contains(word, ignoreCase = true))
            }
        }
    }

    // ---- 2. Identity & empty stack ----

    @Test fun emptyStackChangesNoPixelsAndDoesNotAliasBuffer() {
        val src = gradient(64, 48)
        val out = StudioRenderer.render(src, EditStack.DEFAULT)
        assertEquals(src, out)
        assertNotSame(src.pixels, out.pixels)
    }

    @Test fun zeroMasterIntensityNeutralizesAllColorAndDetailAdjustments() {
        val src = gradient(48, 48)
        val stack = EditStack(
            exposureEv = 1.5f,
            contrast = 0.8f,
            highlights = -0.7f,
            shadows = 0.7f,
            temperature = 0.6f,
            tint = -0.5f,
            saturation = 0.8f,
            vibrance = 0.7f,
            sharpness = 0.9f,
            noiseReduction = 0.8f,
            straightenDeg = 5f,
            intensity = 0f,
        )
        assertTrue(stack.isIdentity)
        val out = StudioRenderer.render(src, stack)
        assertArrayEquals(src.pixels, out.pixels)
    }

    @Test fun sourceBufferIsNeverMutatedByRender() {
        val src = gradient(32, 32)
        val snapshot = src.pixels.copyOf()
        StudioRenderer.render(src, EditStack(exposureEv = 0.8f, saturation = 0.4f, sharpness = 0.5f))
        assertArrayEquals(snapshot, src.pixels)
    }

    @Test fun alphaChannelIsPreservedThroughColorEdits() {
        val src = solid(16, 16, 100, 120, 140, a = 180)
        val out = StudioRenderer.render(src, EditStack(exposureEv = 0.5f, saturation = 0.3f, temperature = 0.3f))
        for (p in out.pixels) {
            assertEquals(180, (p ushr 24) and 0xFF)
        }
    }

    // ---- 3. Light & color adjustments ----

    @Test fun positiveAndNegativeExposureBrightenAndDarken() {
        val mid = solid(16, 16, 100, 100, 100)
        val brighter = StudioRenderer.render(mid, EditStack(exposureEv = 0.8f))
        val darker = StudioRenderer.render(mid, EditStack(exposureEv = -0.8f))
        assertTrue(meanLuma(brighter) > meanLuma(mid) + 40.0)
        assertTrue(meanLuma(darker) < meanLuma(mid) - 30.0)
    }

    @Test fun contrastSpreadsDarkAndLightPixelsApart() {
        val dark = solid(8, 8, 70, 70, 70)
        val bright = solid(8, 8, 190, 190, 190)
        val darkMore = StudioRenderer.render(dark, EditStack(contrast = 0.7f))
        val brightMore = StudioRenderer.render(bright, EditStack(contrast = 0.7f))
        assertTrue(meanLuma(darkMore) < meanLuma(dark))
        assertTrue(meanLuma(brightMore) > meanLuma(bright))
    }

    @Test fun shadowsAffectsDarkPixelsMoreThanBrightPixels() {
        val dark = solid(8, 8, 40, 40, 40)
        val bright = solid(8, 8, 220, 220, 220)
        val darkLifted = StudioRenderer.render(dark, EditStack(shadows = 0.8f))
        val brightLifted = StudioRenderer.render(bright, EditStack(shadows = 0.8f))
        val darkDelta = meanLuma(darkLifted) - meanLuma(dark)
        val brightDelta = meanLuma(brightLifted) - meanLuma(bright)
        assertTrue("Dark delta ($darkDelta) should far exceed bright delta ($brightDelta)", darkDelta > brightDelta * 4.0)
    }

    @Test fun highlightsAffectsBrightPixelsMoreThanDarkPixels() {
        val dark = solid(8, 8, 40, 40, 40)
        val bright = solid(8, 8, 220, 220, 220)
        val darkPulled = StudioRenderer.render(dark, EditStack(highlights = -0.8f))
        val brightPulled = StudioRenderer.render(bright, EditStack(highlights = -0.8f))
        val darkDrop = meanLuma(dark) - meanLuma(darkPulled)
        val brightDrop = meanLuma(bright) - meanLuma(brightPulled)
        assertTrue("Bright drop ($brightDrop) should far exceed dark drop ($darkDrop)", brightDrop > darkDrop * 4.0)
    }

    @Test fun temperatureWarmsAndCoolsWhiteBalance() {
        val neutral = solid(8, 8, 128, 128, 128)
        val warm = meanRgb(StudioRenderer.render(neutral, EditStack(temperature = 0.6f)))
        val cool = meanRgb(StudioRenderer.render(neutral, EditStack(temperature = -0.6f)))
        assertTrue("Warm should boost R (${warm.first}) over B (${warm.third})", warm.first > warm.third + 15.0)
        assertTrue("Cool should boost B (${cool.third}) over R (${cool.first})", cool.third > cool.first + 15.0)
    }

    @Test fun tintShiftsBetweenGreenAndMagenta() {
        val neutral = solid(8, 8, 128, 128, 128)
        val magenta = meanRgb(StudioRenderer.render(neutral, EditStack(tint = 0.6f)))
        val green = meanRgb(StudioRenderer.render(neutral, EditStack(tint = -0.6f)))
        assertTrue(magenta.first > magenta.second + 10.0)
        assertTrue(green.second > green.first + 10.0)
    }

    @Test fun negativeFullSaturationProducesGrayscale() {
        val colorful = solid(8, 8, 210, 90, 50)
        val gray = StudioRenderer.render(colorful, EditStack(saturation = -1f))
        val p = gray.pixels[0]
        val r = (p ushr 16) and 0xFF
        val g = (p ushr 8) and 0xFF
        val b = p and 0xFF
        assertTrue(abs(r - g) <= 1 && abs(g - b) <= 1)
    }

    @Test fun vibranceBoostsMutedColorMoreThanAlreadyVividColor() {
        val muted = solid(8, 8, 140, 120, 115) // chroma = 25
        val vivid = solid(8, 8, 230, 60, 40)   // chroma = 190
        val mutedOut = meanRgb(StudioRenderer.render(muted, EditStack(vibrance = 0.8f)))
        val vividOut = meanRgb(StudioRenderer.render(vivid, EditStack(vibrance = 0.8f)))
        val mutedRatio = (mutedOut.first - mutedOut.third) / (140.0 - 115.0)
        val vividRatio = (vividOut.first - vividOut.third) / (230.0 - 40.0)
        assertTrue("Muted chroma boost ($mutedRatio) should exceed vivid ($vividRatio)", mutedRatio > vividRatio)
    }

    @Test fun masterIntensityHalfScalesExposureEffect() {
        val mid = solid(8, 8, 90, 90, 90)
        val half = meanLuma(StudioRenderer.render(mid, EditStack(exposureEv = 1f, intensity = 0.5f)))
        val full = meanLuma(StudioRenderer.render(mid, EditStack(exposureEv = 1f, intensity = 1f)))
        assertTrue(half > meanLuma(mid) && half < full)
    }

    @Test fun clampingNeverOverflowsChannels() {
        val bright = solid(8, 8, 250, 250, 250)
        val extreme = StudioRenderer.render(bright, EditStack(exposureEv = 2f, contrast = 1f, highlights = 1f))
        for (p in extreme.pixels) {
            assertEquals(255, (p ushr 16) and 0xFF)
            assertEquals(255, (p ushr 8) and 0xFF)
            assertEquals(255, p and 0xFF)
        }
        val extremeWarm = StudioRenderer.render(bright, EditStack(exposureEv = 2f, temperature = 1f))
        for (p in extremeWarm.pixels) {
            assertEquals(255, (p ushr 16) and 0xFF)
            assertTrue(((p ushr 8) and 0xFF) in 0..255)
            assertTrue((p and 0xFF) in 0..255)
        }
    }

    // ---- 4. Detail: sharpness & noise reduction ----

    @Test fun sharpnessIncreasesEdgeContrastOnStepEdge() {
        val w = 16
        val h = 16
        val px = IntArray(w * h) { i -> if (i % w < 8) rgb(80, 80, 80) else rgb(160, 160, 160) }
        val step = StudioImage(w, h, px)
        val sharp = StudioRenderer.render(step, EditStack(sharpness = 0.8f))
        val leftOfEdge = (sharp.pixels[8 * w + 7] ushr 16) and 0xFF
        val rightOfEdge = (sharp.pixels[8 * w + 8] ushr 16) and 0xFF
        assertTrue("Sharpness should widen edge gap: left=$leftOfEdge right=$rightOfEdge", rightOfEdge - leftOfEdge > 80)
    }

    @Test fun noiseReductionLowersPixelVarianceOnNoisyFlatPatch() {
        val rng = Random(7)
        val px = IntArray(32 * 32) {
            val v = (128 + rng.nextInt(-10, 11)).coerceIn(0, 255)
            rgb(v, v, v)
        }
        val noisy = StudioImage(32, 32, px)
        val denoised = StudioRenderer.render(noisy, EditStack(noiseReduction = 0.8f))
        fun variance(img: StudioImage): Double {
            val mean = meanLuma(img)
            return img.pixels.map { (((it ushr 16) and 0xFF) - mean).let { d -> d * d } }.average()
        }
        assertTrue(variance(denoised) < variance(noisy) * 0.7)
    }

    // ---- 5. Geometry: exact crop, rotate, flip & straighten ----

    @Test fun exact90DegreeClockwiseRotationMapsPixelsCorrectly() {
        // 2x3 image:
        // [A, B]
        // [C, D]
        // [E, F]
        // Rotated 90° CW -> 3x2:
        // [E, C, A]
        // [F, D, B]
        val a = rgb(10, 0, 0); val b = rgb(20, 0, 0)
        val c = rgb(30, 0, 0); val d = rgb(40, 0, 0)
        val e = rgb(50, 0, 0); val f = rgb(60, 0, 0)
        val src = StudioImage(2, 3, intArrayOf(a, b, c, d, e, f))
        val rot = StudioRenderer.render(src, EditStack(rotationTurns = 1))
        assertEquals(3, rot.width)
        assertEquals(2, rot.height)
        assertArrayEquals(intArrayOf(e, c, a, f, d, b), rot.pixels)
    }

    @Test fun exact180And270RotationsAndFourTurnsReturnOriginal() {
        val src = StudioImage(3, 2, intArrayOf(1, 2, 3, 4, 5, 6))
        val r180 = StudioRenderer.render(src, EditStack(rotationTurns = 2))
        assertEquals(3, r180.width)
        assertEquals(2, r180.height)
        assertArrayEquals(intArrayOf(6, 5, 4, 3, 2, 1), r180.pixels)

        val r270 = StudioRenderer.render(src, EditStack(rotationTurns = 3))
        assertEquals(2, r270.width)
        assertEquals(3, r270.height)
        assertArrayEquals(intArrayOf(3, 6, 2, 5, 1, 4), r270.pixels)

        val fourTurns = EditStack.DEFAULT.rotatedClockwise(1).rotatedClockwise(3)
        assertEquals(0, fourTurns.rotationTurns)
    }

    @Test fun horizontalAndVerticalFlipsAreExact() {
        val src = StudioImage(2, 2, intArrayOf(1, 2, 3, 4))
        val fh = StudioRenderer.render(src, EditStack(flipHorizontal = true))
        val fv = StudioRenderer.render(src, EditStack(flipVertical = true))
        assertArrayEquals(intArrayOf(2, 1, 4, 3), fh.pixels)
        assertArrayEquals(intArrayOf(3, 4, 1, 2), fv.pixels)
    }

    @Test fun exactCropExtractsExpectedSubRectangle() {
        val w = 10
        val h = 8
        val src = StudioImage(w, h, IntArray(w * h) { it })
        val cropped = StudioRenderer.render(src, EditStack(crop = CropRect(0.2f, 0.25f, 0.8f, 0.75f)))
        assertEquals(6, cropped.width)
        assertEquals(4, cropped.height)
        assertEquals(2 * w + 2, cropped.pixels[0])
        assertEquals(5 * w + 7, cropped.pixels.last())
    }

    @Test fun centeredAspectPresetsProduceAccurateAspectRatios() {
        val squareFromWide = CropRect.centeredForAspect(1600, 1200, AspectPreset.SQUARE_1_1)
        assertEquals(0.75f, squareFromWide.width, 1e-4f)
        assertEquals(1.0f, squareFromWide.height, 1e-4f)

        val portrait45 = CropRect.centeredForAspect(1000, 1000, AspectPreset.PORTRAIT_4_5)
        assertEquals(0.8f, portrait45.width, 1e-4f)
        assertEquals(1.0f, portrait45.height, 1e-4f)

        val wide169 = CropRect.centeredForAspect(1000, 1000, AspectPreset.WIDESCREEN_16_9)
        assertEquals(1.0f, wide169.width, 1e-4f)
        assertEquals(9f / 16f, wide169.height, 1e-4f)

        assertEquals(CropRect.FULL, CropRect.centeredForAspect(1000, 800, AspectPreset.FREE))
    }

    @Test fun straightenPreservesSolidColorWithoutBlackCorners() {
        val color = rgb(180, 110, 75)
        val src = StudioImage(64, 48, IntArray(64 * 48) { color })
        val out = StudioRenderer.render(src, EditStack(straightenDeg = 8f))
        assertEquals(64, out.width)
        assertEquals(48, out.height)
        // Check all 4 corners remain exact solid color (auto-zoom prevents black borders).
        assertEquals(color, out.pixels[0])
        assertEquals(color, out.pixels[63])
        assertEquals(color, out.pixels[47 * 64])
        assertEquals(color, out.pixels[47 * 64 + 63])
    }

    // ---- 6. Undo, redo, bounded history, reset ----

    @Test fun undoAndRedoStepCleanlyThroughSnapshots() {
        val history = EditHistory()
        assertFalse(history.canUndo)
        assertFalse(history.canRedo)

        val s1 = history.update { it.copy(exposureEv = 0.5f) }
        val s2 = history.update { it.copy(contrast = 0.3f) }
        assertEquals(2, history.undoCount)
        assertEquals(s2, history.snapshot())

        assertEquals(s1, history.undo())
        assertTrue(history.canRedo)
        assertEquals(EditStack.DEFAULT, history.undo())
        assertFalse(history.canUndo)

        assertEquals(s1, history.redo())
        assertEquals(s2, history.redo())
        assertFalse(history.canRedo)
    }

    @Test fun applyingNewEditClearsRedoStack() {
        val history = EditHistory()
        history.update { it.copy(exposureEv = 0.4f) }
        history.update { it.copy(contrast = 0.2f) }
        history.undo()
        assertTrue(history.canRedo)

        history.update { it.copy(temperature = 0.3f) }
        assertFalse(history.canRedo)
        assertEquals(0, history.redoCount)
    }

    @Test fun applyingNoOpEditDoesNotPushDuplicateHistoryEntry() {
        val history = EditHistory()
        history.apply(EditStack.DEFAULT)
        assertEquals(0, history.undoCount)
    }

    @Test fun historyRespectsMaxEntriesBound() {
        val history = EditHistory(maxEntries = 3)
        for (i in 1..6) {
            history.update { it.copy(exposureEv = i * 0.2f) }
        }
        assertEquals(3, history.undoCount)
    }

    @Test fun resetAllAndResetOneAreUndoable() {
        val history = EditHistory()
        history.update { it.copy(exposureEv = 0.6f, saturation = 0.4f, rotationTurns = 1) }

        history.resetOne(AdjustmentKind.EXPOSURE_EV)
        assertEquals(0f, history.current.exposureEv, 1e-6f)
        assertEquals(0.4f, history.current.saturation, 1e-6f)
        assertEquals(1, history.current.rotationTurns)

        history.resetAll()
        assertEquals(EditStack.DEFAULT, history.current)

        history.undo()
        assertEquals(0.4f, history.current.saturation, 1e-6f)
    }

    @Test fun resetOneCoversEveryAdjustmentKind() {
        val full = EditStack(
            exposureEv = 1f, contrast = 0.5f, highlights = -0.4f, shadows = 0.4f,
            temperature = 0.3f, tint = -0.3f, saturation = 0.5f, vibrance = 0.5f,
            sharpness = 0.6f, noiseReduction = 0.4f,
            crop = CropRect(0.1f, 0.1f, 0.9f, 0.9f),
            rotationTurns = 2, flipHorizontal = true, flipVertical = true,
            straightenDeg = 4f, intensity = 0.7f,
        )
        var cur = full
        for (kind in AdjustmentKind.entries) {
            cur = cur.resetAdjustment(kind)
        }
        assertEquals(EditStack.DEFAULT, cur)
    }

    @Test fun historyToStringReportsCountsOnly() {
        val history = EditHistory()
        history.update { it.copy(exposureEv = 0.5f) }
        assertEquals("EditHistory(undoCount=1, redoCount=0, isIdentity=false)", history.toString())
    }

    // ---- 7. JSON serialization ----

    @Test fun jsonRoundTripPreservesEveryField() {
        val original = EditStack(
            exposureEv = 0.45f,
            contrast = -0.2f,
            highlights = -0.35f,
            shadows = 0.25f,
            temperature = 0.15f,
            tint = -0.1f,
            saturation = 0.2f,
            vibrance = 0.3f,
            sharpness = 0.4f,
            noiseReduction = 0.2f,
            crop = CropRect(0.1f, 0.05f, 0.9f, 0.95f),
            rotationTurns = 3,
            flipHorizontal = true,
            flipVertical = false,
            straightenDeg = -2.5f,
            intensity = 0.85f,
        )
        val encoded = EditStackCodec.encode(original)
        assertTrue(encoded.contains("\"formatVersion\":1"))
        val decoded = EditStackCodec.decode(encoded)
        assertEquals(original, decoded)
    }

    @Test fun jsonDecodeToleratesUnknownFutureFields() {
        val futureJson = """
            {
              "formatVersion": 2,
              "futureEnvelopeFlag": true,
              "stack": {
                "exposureEv": 0.5,
                "contrast": 0.25,
                "futureFilmGrain": 0.9,
                "crop": { "left": 0.1, "top": 0.1, "right": 0.9, "bottom": 0.9, "futureFeather": 4 }
              }
            }
        """.trimIndent()
        val decoded = EditStackCodec.decode(futureJson)
        assertEquals(0.5f, decoded.exposureEv, 1e-5f)
        assertEquals(0.25f, decoded.contrast, 1e-5f)
        assertEquals(CropRect(0.1f, 0.1f, 0.9f, 0.9f), decoded.crop)
    }

    @Test(expected = IllegalArgumentException::class)
    fun jsonDecodeRejectsInvalidFormatVersion() {
        EditStackCodec.decode("""{"formatVersion": 0, "stack": {}}""")
    }

    // ---- 8. Auto-enhance ----

    @Test fun autoEnhanceBrightensAndLiftsShadowsOnDarkImage() {
        val dark = solid(64, 64, 30, 32, 34)
        val suggested = AutoEnhancer.suggest(dark)
        assertTrue("Expected positive exposureEv, got ${suggested.exposureEv}", suggested.exposureEv > 0.2f)
        assertTrue("Expected shadow lift, got ${suggested.shadows}", suggested.shadows > 0f)
        val enhanced = StudioRenderer.render(dark, suggested)
        assertTrue(meanLuma(enhanced) > meanLuma(dark) + 15.0)
    }

    @Test fun autoEnhanceDarkensAndPullsHighlightsOnOverexposedImage() {
        val bright = solid(64, 64, 238, 240, 242)
        val suggested = AutoEnhancer.suggest(bright)
        assertTrue("Expected negative exposureEv, got ${suggested.exposureEv}", suggested.exposureEv < -0.2f)
        assertTrue("Expected negative highlights, got ${suggested.highlights}", suggested.highlights < 0f)
        val enhanced = StudioRenderer.render(bright, suggested)
        assertTrue(meanLuma(enhanced) < meanLuma(bright) - 15.0)
    }

    @Test fun autoEnhanceCoolsDownWarmOrangeCast() {
        val px = IntArray(64 * 64) { i ->
            val x = i % 64
            val base = 60 + x * 2 // natural contrast range 60..186
            rgb((base + 55).coerceAtMost(255), base, (base - 45).coerceAtLeast(0))
        }
        val warmCast = StudioImage(64, 64, px)
        val suggested = AutoEnhancer.suggest(warmCast)
        assertTrue("Expected negative temperature to cool warm cast, got ${suggested.temperature}", suggested.temperature < -0.1f)
        val (rBefore, _, bBefore) = meanRgb(warmCast)
        val (rAfter, _, bAfter) = meanRgb(StudioRenderer.render(warmCast, suggested))
        assertTrue("Expected R-B to shrink: before=${rBefore - bBefore}, after=${rAfter - bAfter}", (rAfter - bAfter) < (rBefore - bBefore))
    }

    @Test fun autoEnhanceWarmsUpCoolBlueCast() {
        val coolCast = solid(64, 64, 85, 130, 190)
        val suggested = AutoEnhancer.suggest(coolCast)
        assertTrue("Expected positive temperature to warm cool cast, got ${suggested.temperature}", suggested.temperature > 0.1f)
    }

    @Test fun autoEnhanceCounterBalancesGreenCastWithTint() {
        val greenCast = solid(64, 64, 110, 175, 110)
        val suggested = AutoEnhancer.suggest(greenCast)
        assertTrue("Expected positive tint to reduce green cast, got ${suggested.tint}", suggested.tint > 0.1f)
    }

    @Test fun autoEnhanceAddsSubtleContrastOnFlatImage() {
        val flat = solid(64, 64, 128, 128, 128)
        val suggested = AutoEnhancer.suggest(flat)
        assertTrue(suggested.contrast > 0.1f)
        assertEquals(0f, suggested.exposureEv, 1e-5f)
    }

    @Test fun autoEnhanceStaysSubtleOnBalancedColorfulGradient() {
        val balanced = gradient(64, 64)
        val suggested = AutoEnhancer.suggest(balanced)
        assertTrue(abs(suggested.exposureEv) <= 0.15f)
        assertTrue(abs(suggested.temperature) <= 0.45f)
        assertEquals(CropRect.FULL, suggested.crop)
        assertEquals(0, suggested.rotationTurns)
    }

    // ---- 9. Speed (< 150 ms for 1024x1024 on CI) ----

    @Test fun renders1024pxImageUnder150Ms() {
        val src = gradient(1024, 1024)
        val stack = EditStack(
            exposureEv = 0.35f,
            contrast = 0.2f,
            highlights = -0.25f,
            shadows = 0.25f,
            temperature = 0.15f,
            tint = -0.05f,
            saturation = 0.15f,
            vibrance = 0.2f,
            sharpness = 0.35f,
            noiseReduction = 0.25f,
        )

        // Warm up JIT.
        repeat(4) {
            val out = StudioRenderer.render(src, stack)
            assertEquals(1024, out.width)
        }

        val runs = 10
        val timesNs = LongArray(runs)
        for (i in 0 until runs) {
            val start = System.nanoTime()
            val out = StudioRenderer.render(src, stack)
            timesNs[i] = System.nanoTime() - start
            assertEquals(1024, out.height)
        }
        timesNs.sort()
        val medianMs = timesNs[runs / 2] / 1_000_000.0
        assertTrue("Expected 1024x1024 render under 150 ms, got median=${"%.2f".format(medianMs)} ms", medianMs < 150.0)
    }
}
