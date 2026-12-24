package app.parlance.feature.recording

import android.graphics.Bitmap
import android.net.Uri
import android.os.Looper
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.sqlite.driver.AndroidSQLiteDriver
import app.parlance.core.common.ConversationHandoff
import app.parlance.core.common.StyleHandoff
import app.parlance.core.gateway.CapRecord
import app.parlance.core.gateway.CapStorage
import app.parlance.core.gateway.ChatImage
import app.parlance.core.gateway.ChatReadOutcome
import app.parlance.core.gateway.ChatReader
import app.parlance.core.gateway.DailyRequestCap
import app.parlance.core.gateway.PreparedSortRequest
import app.parlance.core.gateway.ProfileReadOutcome
import app.parlance.core.gateway.ProfileReader
import app.parlance.core.gateway.ScreenshotReading
import app.parlance.core.gateway.SenderSortOutcome
import app.parlance.core.model.ConnectionId
import app.parlance.core.model.Fact
import app.parlance.core.vault.ConnectionVault
import app.parlance.core.vault.UnencryptedTestVault
import app.parlance.core.vault.UnencryptedVaultForTests
import app.parlance.core.vault.unencryptedVaultForTests
import java.time.Clock
import java.util.UUID
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf

internal val TEST_VIDEO: Uri = Uri.parse("content://test.recordings/1")

/** TEST ONLY: generated frames, whose bytes name them so tests can see which were sent. */
internal fun testFrames(count: Int): List<RecordedFrame> =
    List(count) { RecordedFrame(ChatImage("image/jpeg", "TEST-FRAME-$it".toByteArray()), thumbnail(), gapBefore = it == 1) }

private fun thumbnail(): ImageBitmap = Bitmap.createBitmap(9, 16, Bitmap.Config.ARGB_8888).asImageBitmap()

internal fun ScreenshotReading.frameNumbers(): List<Int> =
    screenshots.map { String(it.single().bytes).substringAfterLast('-').toInt() }

/**
 * TEST FAKES around the recording screen's real logic, with X Vault's real logic on a plain
 * database. Everyone and everything in it is invented.
 */
@OptIn(UnencryptedVaultForTests::class)
internal class RecordingTestWorld : AutoCloseable {
    var found: FramesResult = FramesResult.Found(testFrames(3), leftOut = 0)
    var findingGate: CompletableDeferred<Unit>? = null
    var findingSecondsLeft: Long? = null
    val chatReadings = mutableListOf<List<Int>>()
    val profileReadings = mutableListOf<List<Int>>()
    var chatAnswer: (List<Int>) -> ChatReadOutcome = { ChatReadOutcome.NothingFound }
    var profileAnswer: (List<Int>) -> ProfileReadOutcome = { ProfileReadOutcome.NothingFound }
    val savedToGallery = mutableListOf<List<ChatImage>>()
    val handoff = ConversationHandoff()
    val style = StyleHandoff()
    var limits: FrameLimits? = null
    val inbox = RecordingInbox()
    private var record: CapRecord? = null

    private val context = RuntimeEnvironment.getApplication()
    private val testVault: UnencryptedTestVault = unencryptedVaultForTests(
        context = context,
        file = context.getDatabasePath("recording-test-${UUID.randomUUID()}.db"),
        driver = AndroidSQLiteDriver(),
        clock = Clock.systemUTC(),
    )
    val vault: ConnectionVault get() = testVault

    fun viewModel() = RecordingViewModel(
        recordingFrames = object : RecordingFrames {
            override suspend fun from(video: Uri, limits: FrameLimits, onProgress: (Float) -> Unit): FramesResult =
                from(video, limits, onProgress, {})

            override suspend fun from(
                video: Uri,
                limits: FrameLimits,
                onProgress: (Float) -> Unit,
                onSecondsLeft: (Long?) -> Unit,
            ): FramesResult {
                this@RecordingTestWorld.limits = limits
                onProgress(0.5f)
                onSecondsLeft(findingSecondsLeft)
                findingGate?.await()
                return found
            }
        },
        chatReader = object : ChatReader {
            override suspend fun readScreenshots(reading: ScreenshotReading): ChatReadOutcome =
                reading.frameNumbers().also { chatReadings += it }.let(chatAnswer)

            override suspend fun sortSenders(request: PreparedSortRequest): SenderSortOutcome = error("Not used here")
        },
        profileReader = object : ProfileReader {
            override suspend fun readProfile(reading: ScreenshotReading): ProfileReadOutcome =
                reading.frameNumbers().also { profileReadings += it }.let(profileAnswer)
        },
        cap = DailyRequestCap(
            object : CapStorage {
                override fun read(): CapRecord? = record

                override fun write(record: CapRecord) {
                    this@RecordingTestWorld.record = record
                }
            },
        ),
        vault = vault,
        conversations = handoff,
        style = style,
        gallery = object : GallerySaver {
            override suspend fun save(pictures: List<ChatImage>): Int {
                savedToGallery += pictures
                return pictures.size
            }
        },
        inbox = inbox,
    )

    fun person(name: String): ConnectionId = runBlocking { vault.createConnection(name).id }

    fun facts(id: ConnectionId): List<Fact> = runBlocking { vault.withConnection(id) { it.facts.all() } }

    fun nameOf(id: ConnectionId): String = runBlocking { vault.withConnection(id) { it.connection().displayName } }

    override fun close() = testVault.close()
}

/** Waits for the vault's background threads, running the main looper's messages meanwhile. */
internal fun waitUntil(what: String, condition: () -> Boolean) {
    val end = System.nanoTime() + 10_000_000_000L
    while (!condition()) {
        check(System.nanoTime() < end) { "Waited 10 s for: $what" }
        shadowOf(Looper.getMainLooper()).idle()
        Thread.sleep(5)
    }
}
