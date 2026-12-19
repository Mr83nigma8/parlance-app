package app.parlance.core.photoquality

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sqrt

/**
 * TEST DATA. Every test image is mathematically generated; no real photos are used.
 */
class PhotoQualityEngineTest {

    // ---- Validation & privacy ----

    @Test(expected = IllegalArgumentException::class)
    fun rejectsZeroWidth() {
        ArgbImage(0, 10, IntArray(0))
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsZeroHeight() {
        ArgbImage(10, 0, IntArray(0))
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsMismatchedPixelLength() {
        ArgbImage(10, 10, IntArray(99))
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsZeroTotalWeights() {
        ScoringWeights(sharpness = 0.0, exposure = 0.0, contrast = 0.0, noise = 0.0, colorfulness = 0.0)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsOutOfRangeDuplicateThreshold() {
        PhotoQualityAnalyzer(maxDuplicateDistance = 65)
    }

    @Test
    fun emptyAndSinglePhotoBatchesHaveNoDuplicates() {
        val analyzer = PhotoQualityAnalyzer()
        val empty = analyzer.analyzeBatch(emptyList())
        assertTrue(empty.results.isEmpty())
        assertTrue(empty.duplicateGroups.isEmpty())
        assertTrue(empty.uniqueBestIndices.isEmpty())

        val single = analyzer.analyzeBatch(listOf(SyntheticImages.structuredScene(128, 128)))
        assertEquals(1, single.results.size)
        assertTrue(single.duplicateGroups.isEmpty())
        assertEquals(listOf(0), single.uniqueBestIndices)
        assertNull(single.results.single().duplicateOfIndex)
    }

    @Test
    fun argbImageToStringOmitsPixels() {
        val sentinel = SyntheticImages.rgb(12, 34, 56)
        val image = SyntheticImages.solid(4, 3, sentinel)
        val text = image.toString()
        assertEquals("ArgbImage(width=4, height=3)", text)
        assertFalse(text.contains(sentinel.toString()))
    }

    @Test
    fun handlesTinyAndStripImagesWithoutErrors() {
        val analyzer = PhotoQualityAnalyzer()
        val images = listOf(
            SyntheticImages.solid(1, 1, SyntheticImages.gray(128)),
            SyntheticImages.solid(2, 2, SyntheticImages.gray(200)),
            SyntheticImages.horizontalGrayGradient(1000, 2),
        )
        for (image in images) {
            val result = analyzer.analyze(image)
            assertTrue(result.score in 0..100)
            assertTrue(result.metrics.sharpness.isFinite())
            assertTrue(result.metrics.meanBrightness.isFinite())
            assertTrue(result.metrics.contrast.isFinite())
            assertTrue(result.metrics.noise.isFinite())
            assertTrue(result.metrics.colorfulness.isFinite())
        }
    }

    // ---- Downscaling ----

    @Test
    fun downscalePreservesAspectRatioForLandscapeAndPortrait() {
        val landscape = SyntheticImages.solid(1024, 768, SyntheticImages.rgb(80, 120, 160))
        val scaledLandscape = ImageDownscaler.downscale(landscape)
        assertEquals(512, scaledLandscape.width)
        assertEquals(384, scaledLandscape.height)

        val portrait = SyntheticImages.solid(768, 1024, SyntheticImages.rgb(80, 120, 160))
        val scaledPortrait = ImageDownscaler.downscale(portrait)
        assertEquals(384, scaledPortrait.width)
        assertEquals(512, scaledPortrait.height)
    }

    @Test
    fun downscaleReturnsImageUnchangedWhenAlreadyWithinLimit() {
        val small = SyntheticImages.solid(400, 300, SyntheticImages.gray(120))
        assertSame(small, ImageDownscaler.downscale(small, maxLongSide = 512))

        val exact = SyntheticImages.solid(512, 384, SyntheticImages.gray(120))
        assertSame(exact, ImageDownscaler.downscale(exact, maxLongSide = 512))
    }

    @Test
    fun downscaleAreaAveragingPreservesSolidColorAndAveragesCheckerboard() {
        val color = SyntheticImages.rgb(73, 149, 211, a = 240)
        val solid = SyntheticImages.solid(900, 600, color)
        val scaledSolid = ImageDownscaler.downscale(solid, maxLongSide = 512)
        for (pixel in scaledSolid.pixels) {
            assertEquals(color, pixel)
        }

        // 1-pixel checkerboard (0 and 255) downscaled by exactly 2x averages every 2x2 block to 128.
        val fineChecker = SyntheticImages.checkerboard(
            width = 1024,
            height = 1024,
            cellSize = 1,
            light = SyntheticImages.gray(255),
            dark = SyntheticImages.gray(0),
        )
        val half = ImageDownscaler.downscale(fineChecker, maxLongSide = 512)
        assertEquals(512, half.width)
        assertEquals(512, half.height)
        for (pixel in half.pixels) {
            val r = (pixel ushr 16) and 0xFF
            val g = (pixel ushr 8) and 0xFF
            val b = pixel and 0xFF
            assertTrue("Expected averaged mid-gray ~128, got ($r,$g,$b)", r in 127..128 && g in 127..128 && b in 127..128)
        }
    }

    @Test
    fun downscaleNonIntegerRatioPreservesMeanBrightness() {
        val gradient = SyntheticImages.horizontalGrayGradient(1000, 750)
        val originalMean = PhotoMetricsCalculator.measure(gradient).meanBrightness
        val scaled = ImageDownscaler.downscale(gradient, maxLongSide = 512)
        val scaledMean = PhotoMetricsCalculator.measure(scaled).meanBrightness
        assertEquals(512, scaled.width)
        assertEquals(384, scaled.height)
        assertEquals(originalMean, scaledMean, 0.005)
    }

    // ---- Metrics: Sharpness, Exposure, Contrast, Noise, Colorfulness ----

    @Test
    fun sharpCheckerboardHasMuchHigherSharpnessThanBlurredCheckerboard() {
        val sharp = SyntheticImages.checkerboard(256, 256, cellSize = 16)
        val mildlyBlurred = SyntheticImages.boxBlur(sharp, radius = 3, passes = 1)
        val heavilyBlurred = SyntheticImages.boxBlur(sharp, radius = 5, passes = 3)

        val sharpMetrics = PhotoMetricsCalculator.measure(sharp)
        val mildMetrics = PhotoMetricsCalculator.measure(mildlyBlurred)
        val heavyMetrics = PhotoMetricsCalculator.measure(heavilyBlurred)

        assertTrue(
            "Sharp (${sharpMetrics.sharpness}) should far exceed mildly blurred (${mildMetrics.sharpness})",
            sharpMetrics.sharpness > mildMetrics.sharpness * 5.0,
        )
        assertTrue(
            "Mildly blurred (${mildMetrics.sharpness}) should exceed heavily blurred (${heavyMetrics.sharpness})",
            mildMetrics.sharpness > heavyMetrics.sharpness * 3.0,
        )
        assertTrue(
            "Heavily blurred sharpness (${heavyMetrics.sharpness}) should be low",
            heavyMetrics.sharpness < 45.0,
        )
    }

    @Test
    fun blackWhiteAndMidGrayFramesReportExactExposureAndZeroContrast() {
        val black = PhotoMetricsCalculator.measure(SyntheticImages.solid(128, 128, SyntheticImages.gray(0)))
        assertEquals(0.0, black.meanBrightness, 1e-6)
        assertEquals(1.0, black.clippedShadows, 1e-6)
        assertEquals(0.0, black.clippedHighlights, 1e-6)
        assertEquals(0.0, black.contrast, 1e-6)
        assertEquals(0.0, black.sharpness, 1e-6)
        assertEquals(0.0, black.noise, 1e-6)
        assertEquals(0.0, black.colorfulness, 1e-6)

        val white = PhotoMetricsCalculator.measure(SyntheticImages.solid(128, 128, SyntheticImages.gray(255)))
        assertEquals(1.0, white.meanBrightness, 1e-6)
        assertEquals(0.0, white.clippedShadows, 1e-6)
        assertEquals(1.0, white.clippedHighlights, 1e-6)
        assertEquals(0.0, white.contrast, 1e-6)
        assertEquals(0.0, white.sharpness, 1e-6)
        assertEquals(0.0, white.noise, 1e-6)
        assertEquals(0.0, white.colorfulness, 1e-6)

        val mid = PhotoMetricsCalculator.measure(SyntheticImages.solid(128, 128, SyntheticImages.gray(128)))
        assertEquals(128.0 / 255.0, mid.meanBrightness, 1e-4)
        assertEquals(0.0, mid.clippedShadows, 1e-6)
        assertEquals(0.0, mid.clippedHighlights, 1e-6)
        assertEquals(0.0, mid.contrast, 1e-6)
    }

    @Test
    fun gradientReportsExpectedBrightnessContrastAndLowSharpness() {
        val fullGradient = SyntheticImages.horizontalGrayGradient(256, 128, startGray = 0, endGray = 255)
        val metrics = PhotoMetricsCalculator.measure(fullGradient)
        assertEquals(0.5, metrics.meanBrightness, 0.01)
        // Standard deviation of uniform [0, 1] is 1 / sqrt(12) ≈ 0.2887.
        assertEquals(1.0 / sqrt(12.0), metrics.contrast, 0.01)
        assertTrue("Small shadow clip share on full gradient", metrics.clippedShadows in 0.01..0.04)
        assertTrue("Small highlight clip share on full gradient", metrics.clippedHighlights in 0.01..0.04)
        assertEquals("Linear gradient has zero second derivative", 0.0, metrics.sharpness, 1e-3)
        assertEquals("Clean linear gradient has zero noise", 0.0, metrics.noise, 1e-3)
        assertEquals("Grayscale gradient has zero colorfulness", 0.0, metrics.colorfulness, 1e-6)

        val lowContrastGradient = SyntheticImages.horizontalGrayGradient(256, 128, startGray = 110, endGray = 145)
        val lowMetrics = PhotoMetricsCalculator.measure(lowContrastGradient)
        assertTrue("Full gradient contrast (${metrics.contrast}) > low contrast (${lowMetrics.contrast})",
            metrics.contrast > lowMetrics.contrast * 4.0)
    }

    @Test
    fun noiseEstimateTracksAddedNoiseOnFlatGradientAndCheckerboard() {
        val cleanGradient = SyntheticImages.horizontalGrayGradient(256, 256, startGray = 40, endGray = 215)
        val lightNoise = SyntheticImages.addGaussianNoise(cleanGradient, sigma = 10.0, seed = 101L)
        val heavyNoise = SyntheticImages.addGaussianNoise(cleanGradient, sigma = 25.0, seed = 202L)

        val cleanM = PhotoMetricsCalculator.measure(cleanGradient)
        val lightM = PhotoMetricsCalculator.measure(lightNoise)
        val heavyM = PhotoMetricsCalculator.measure(heavyNoise)

        assertTrue("Clean gradient noise (${cleanM.noise}) should be near zero", cleanM.noise < 1.0)
        assertEquals("Light noise estimate should track sigma ~10", 10.0, lightM.noise, 1.5)
        assertEquals("Heavy noise estimate should track sigma ~25", 25.0, heavyM.noise, 2.5)
        assertTrue(heavyM.noise > lightM.noise * 2.0)

        // Sharp checkerboard edges must not look like heavy noise.
        val cleanChecker = SyntheticImages.checkerboard(256, 256, cellSize = 16)
        val checkerM = PhotoMetricsCalculator.measure(cleanChecker)
        assertTrue("Clean 16px checkerboard noise (${checkerM.noise}) should stay low", checkerM.noise < 2.0)
    }

    @Test
    fun colorfulnessDistinguishesGrayscaleMutedAndVibrantImages() {
        val grayscale = SyntheticImages.horizontalGrayGradient(256, 256)
        val muted = SyntheticImages.checkerboard(
            256, 256, 16,
            light = SyntheticImages.rgb(142, 134, 126),
            dark = SyntheticImages.rgb(112, 118, 124),
        )
        val vibrant = SyntheticImages.colorfulGradient(256, 256)

        val grayM = PhotoMetricsCalculator.measure(grayscale)
        val mutedM = PhotoMetricsCalculator.measure(muted)
        val vibrantM = PhotoMetricsCalculator.measure(vibrant)

        assertEquals(0.0, grayM.colorfulness, 1e-6)
        assertTrue("Muted colorfulness (${mutedM.colorfulness}) should be positive but modest", mutedM.colorfulness in 2.0..20.0)
        assertTrue("Vibrant colorfulness (${vibrantM.colorfulness}) should be high", vibrantM.colorfulness > 50.0)
        assertTrue(vibrantM.colorfulness > mutedM.colorfulness * 3.0)
    }

    // ---- Duplicates: dHash, Hamming distance, grouping & sharpest pick ----

    @Test
    fun hammingDistanceCountsDifferingBits() {
        assertEquals(0, DifferenceHash.hammingDistance(0L, 0L))
        assertEquals(64, DifferenceHash.hammingDistance(0L, -1L))
        assertEquals(1, DifferenceHash.hammingDistance(1L shl 63, 0L))
        assertEquals(3, DifferenceHash.hammingDistance(0b10110L, 0b00011L))
    }

    @Test
    fun dHashMatchesRescaledShiftedAndSlightlyBlurredCopiesButSeparatesDifferentScenes() {
        val base = SyntheticImages.structuredScene(512, 384, variant = 0)
        val exactCopy = ArgbImage(base.width, base.height, base.pixels.copyOf())
        val rescaledUp = SyntheticImages.rescaleBilinear(base, 1024, 768)
        val rescaledDown = SyntheticImages.rescaleBilinear(base, 256, 192)
        val shifted = SyntheticImages.shift(base, dx = 10, dy = 8)
        val blurred = SyntheticImages.boxBlur(base, radius = 4, passes = 2)
        val different = SyntheticImages.structuredScene(512, 384, variant = 1)

        val baseHash = DifferenceHash.compute(base)
        assertEquals(0, DifferenceHash.hammingDistance(baseHash, DifferenceHash.compute(exactCopy)))

        val distUp = DifferenceHash.hammingDistance(baseHash, DifferenceHash.compute(rescaledUp))
        val distDown = DifferenceHash.hammingDistance(baseHash, DifferenceHash.compute(rescaledDown))
        val distShifted = DifferenceHash.hammingDistance(baseHash, DifferenceHash.compute(shifted))
        val distBlurred = DifferenceHash.hammingDistance(baseHash, DifferenceHash.compute(blurred))
        val distDifferent = DifferenceHash.hammingDistance(baseHash, DifferenceHash.compute(different))

        assertTrue("Upscaled copy distance ($distUp) should be <= 4", distUp <= 4)
        assertTrue("Downscaled copy distance ($distDown) should be <= 4", distDown <= 4)
        assertTrue("Shifted copy distance ($distShifted) should be <= 10", distShifted <= 10)
        assertTrue("Blurred copy distance ($distBlurred) should be <= 6", distBlurred <= 6)
        assertTrue("Different scene distance ($distDifferent) should be > 15", distDifferent > 15)
    }

    @Test
    fun duplicateGrouperHonorsThresholdAndPicksSharpestPhoto() {
        val photos = listOf(
            PhotoFingerprint(index = 0, dHash = 0b0000L, sharpness = 120.0),
            PhotoFingerprint(index = 1, dHash = 0b0011L, sharpness = 540.0), // distance 2 from 0, sharpest
            PhotoFingerprint(index = 2, dHash = 0b0111L, sharpness = 210.0), // distance 1 from 1, 3 from 0
            PhotoFingerprint(index = 3, dHash = -1L, sharpness = 800.0),     // completely distinct
        )

        val looseGroups = DuplicateGrouper.group(photos, maxHammingDistance = 3)
        assertEquals(1, looseGroups.size)
        assertEquals(listOf(0, 1, 2), looseGroups[0].memberIndices)
        assertEquals(1, looseGroups[0].sharpestIndex)
        assertEquals(listOf(0, 2), looseGroups[0].redundantIndices)

        // Threshold 0 requires exact bit equality -> no groups.
        assertTrue(DuplicateGrouper.group(photos, maxHammingDistance = 0).isEmpty())

        // Threshold 1 groups only 1 and 2 (distance 1), leaving 0 out.
        val tightGroups = DuplicateGrouper.group(photos, maxHammingDistance = 1)
        assertEquals(1, tightGroups.size)
        assertEquals(listOf(1, 2), tightGroups[0].memberIndices)
        assertEquals(1, tightGroups[0].sharpestIndex)
    }

    @Test
    fun duplicateGrouperBreaksSharpnessTiesDeterministically() {
        val photos = listOf(
            PhotoFingerprint(index = 0, dHash = 12345L, sharpness = 300.0, tieBreakerScore = 70),
            PhotoFingerprint(index = 1, dHash = 12345L, sharpness = 300.0, tieBreakerScore = 85),
            PhotoFingerprint(index = 2, dHash = 12345L, sharpness = 300.0, tieBreakerScore = 85),
        )
        val group = DuplicateGrouper.group(photos, maxHammingDistance = 0).single()
        assertEquals(1, group.sharpestIndex)
    }

    // ---- Scoring & plain reasons ----

    @Test
    fun scoresAndReasonsReflectTechnicalDefectsOnly() {
        val analyzer = PhotoQualityAnalyzer()

        val goodScene = analyzer.analyze(SyntheticImages.structuredScene(512, 384, variant = 0))
        assertTrue("Well-exposed sharp colorful scene should score >= 80, got ${goodScene.score}", goodScene.score >= 80)
        assertTrue("Good scene should have no defect reasons, got ${goodScene.reasons}", goodScene.reasons.isEmpty())

        val blurryScene = analyzer.analyze(
            SyntheticImages.boxBlur(SyntheticImages.structuredScene(512, 384, variant = 0), radius = 5, passes = 3),
        )
        assertTrue("Good scene (${goodScene.score}) must outscore blurry (${blurryScene.score})", goodScene.score > blurryScene.score + 15)
        assertTrue(
            "Blurry scene should explain blur, got ${blurryScene.reasons}",
            blurryScene.reasons.any { it.contains("blurry") },
        )

        val darkFrame = analyzer.analyze(SyntheticImages.solid(256, 256, SyntheticImages.gray(0)))
        assertTrue("Black frame should score low, got ${darkFrame.score}", darkFrame.score <= 25)
        assertTrue("Black frame should mention 'very dark', got ${darkFrame.reasons}", "very dark" in darkFrame.reasons)

        val whiteFrame = analyzer.analyze(SyntheticImages.solid(256, 256, SyntheticImages.gray(255)))
        assertTrue("White frame should score low, got ${whiteFrame.score}", whiteFrame.score <= 25)
        assertTrue("White frame should mention 'very bright', got ${whiteFrame.reasons}", "very bright" in whiteFrame.reasons)

        val noisyFlat = analyzer.analyze(
            SyntheticImages.addGaussianNoise(SyntheticImages.solid(256, 256, SyntheticImages.gray(128)), sigma = 25.0, seed = 7L),
        )
        assertTrue("Noisy flat frame should mention grainy, got ${noisyFlat.reasons}", noisyFlat.reasons.any { it.contains("grainy") })
        assertTrue("Noisy flat frame must not score high (${noisyFlat.score})", noisyFlat.score < 50)

        val noisyScene = analyzer.analyze(
            SyntheticImages.addGaussianNoise(SyntheticImages.structuredScene(512, 384, variant = 0), sigma = 22.0, seed = 9L),
        )
        assertTrue("Clean scene (${goodScene.score}) must outscore noisy scene (${noisyScene.score})", goodScene.score > noisyScene.score)
        assertTrue("Noisy scene should mention grainy, got ${noisyScene.reasons}", noisyScene.reasons.any { it.contains("grainy") })
    }

    @Test
    fun batchAnalysisGroupsShiftedRescaledAndBlurredCopiesAndCitesSharpestPhoto() {
        val sharpOriginal = SyntheticImages.structuredScene(512, 384, variant = 0)
        val blurryCopy = SyntheticImages.boxBlur(sharpOriginal, radius = 4, passes = 2)
        val shiftedCopy = SyntheticImages.shift(SyntheticImages.boxBlur(sharpOriginal, radius = 2, passes = 1), dx = 8, dy = 6)
        val rescaledSharp = SyntheticImages.rescaleBilinear(sharpOriginal, 1024, 768)
        val distinctPhoto = SyntheticImages.structuredScene(512, 384, variant = 1)

        // Put the sharpest copy at index 2 (1-based "photo 3") to verify exact numbering.
        val report = PhotoQualityAnalyzer().analyzeBatch(
            listOf(blurryCopy, shiftedCopy, sharpOriginal, distinctPhoto, rescaledSharp),
        )

        assertEquals(5, report.results.size)
        assertEquals(1, report.duplicateGroups.size)

        val group = report.duplicateGroups.single()
        assertEquals(listOf(0, 1, 2, 4), group.memberIndices)
        assertEquals(2, group.sharpestIndex)

        // Distinct photo (index 3) and sharpest keeper (index 2) remain in uniqueBestIndices.
        assertEquals(listOf(2, 3), report.uniqueBestIndices)

        assertNull(report.results[2].duplicateOfIndex)
        assertNull(report.results[3].duplicateOfIndex)
        assertEquals(2, report.results[0].duplicateOfIndex)
        assertEquals(2, report.results[1].duplicateOfIndex)
        assertEquals(2, report.results[4].duplicateOfIndex)

        assertTrue(
            "Expected 'nearly the same as photo 3', got ${report.results[0].reasons}",
            "nearly the same as photo 3" in report.results[0].reasons,
        )
        assertTrue(
            "Keeper (${report.results[2].score}) should score higher than blurred duplicate (${report.results[0].score})",
            report.results[2].score > report.results[0].score,
        )
    }

    @Test
    fun customWeightsLiveInOnePlaceAndControlScoring() {
        val grayscaleSharp = SyntheticImages.checkerboard(256, 256, cellSize = 16, light = SyntheticImages.gray(220), dark = SyntheticImages.gray(35))
        val metrics = PhotoMetricsCalculator.measure(grayscaleSharp)

        val sharpnessOnly = QualityScorer.score(
            metrics,
            weights = ScoringWeights(sharpness = 1.0, exposure = 0.0, contrast = 0.0, noise = 0.0, colorfulness = 0.0),
        )
        val colorOnly = QualityScorer.score(
            metrics,
            weights = ScoringWeights(sharpness = 0.0, exposure = 0.0, contrast = 0.0, noise = 0.0, colorfulness = 1.0),
        )
        assertTrue("Sharpness-only score (${sharpnessOnly.score}) should be near 100", sharpnessOnly.score >= 95)
        assertEquals("Color-only score on grayscale should be 0", 0, colorOnly.score)

        val noDupPenalty = QualityScorer.score(metrics, weights = ScoringWeights(duplicatePenalty = 0.0), duplicateOfIndex = 2)
        val withDupPenalty = QualityScorer.score(metrics, weights = ScoringWeights(duplicatePenalty = 25.0), duplicateOfIndex = 2)
        assertEquals(noDupPenalty.score - 25, withDupPenalty.score)
        assertTrue("nearly the same as photo 3" in withDupPenalty.reasons)
    }

    @Test
    fun reasonsJudgePhotoQualityOnlyNeverPeople() {
        val forbidden = listOf("attractive", "ugly", "pretty", "handsome", "match", "success", "worth", "face", "person", "hot")
            .map { Regex("\\b$it\\b", RegexOption.IGNORE_CASE) }
        val testCases = listOf(
            PhotoMetrics(0.0, 0.0, 1.0, 0.0, 0.0, 0.0, 0.0),
            PhotoMetrics(80.0, 0.22, 0.30, 0.0, 0.10, 12.0, 5.0),
            PhotoMetrics(20.0, 0.90, 0.0, 0.50, 0.05, 25.0, 8.0),
            PhotoMetrics(200.0, 0.50, 0.0, 0.20, 0.25, 2.0, 50.0),
        )
        for (metrics in testCases) {
            val assessment = QualityScorer.score(metrics, duplicateOfIndex = 1)
            for (reason in assessment.reasons) {
                assertTrue(reason.isNotBlank())
                for (pattern in forbidden) {
                    assertFalse("Reason '$reason' must not match ${pattern.pattern}", pattern.containsMatchIn(reason))
                }
            }
        }
    }

    // ---- Performance ----

    @Test
    fun analyzes512pxImageWellUnder50Ms() {
        val analyzer = PhotoQualityAnalyzer()
        val image = SyntheticImages.structuredScene(512, 512, variant = 0)

        // Warm up JIT before timing.
        repeat(8) {
            val warmup = analyzer.analyze(image)
            assertNotNull(warmup)
        }

        val runs = 20
        val durationsNs = LongArray(runs)
        for (i in 0 until runs) {
            val start = System.nanoTime()
            val result = analyzer.analyze(image)
            durationsNs[i] = System.nanoTime() - start
            assertTrue(result.score in 0..100)
        }

        durationsNs.sort()
        val medianMs = durationsNs[runs / 2] / 1_000_000.0
        val meanMs = durationsNs.average() / 1_000_000.0
        assertTrue(
            "Expected 512x512 analysis well under 50 ms, got median=${"%.2f".format(medianMs)} ms, mean=${"%.2f".format(meanMs)} ms",
            medianMs < 50.0 && meanMs < 50.0,
        )
    }
}
