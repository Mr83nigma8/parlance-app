package app.parlance.update

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.parlance.BuildConfig
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.IOException
import java.net.URL
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton
import javax.net.ssl.HttpsURLConnection
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

sealed interface UpdateState {
    data object None : UpdateState
    data class Ready(val build: NewBuild) : UpdateState
    data class Downloading(val build: NewBuild, val percent: Int) : UpdateState

    /** Android is asking him, or installing. */
    data class Installing(val build: NewBuild) : UpdateState
    data class Failed(val build: NewBuild) : UpdateState
}

/**
 * One-tap updates (owner approved, 2026-12-24). It looks at the project's release page at most every six
 * hours while the home screen shows, and sends nothing about him or the app. The download must match the
 * fingerprint GitHub lists, be Parlance, and be newer. Android then asks him, and installs it only if it's
 * signed with the same key. It needs the project to be public. Main thread only.
 */
@Singleton
class AppUpdater @Inject constructor(@param:ApplicationContext private val context: Context) {
    var state by mutableStateOf<UpdateState>(UpdateState.None)
        private set
    private var lookedAt: Long? = null

    /** Stands in for GitHub in tests. */
    internal var fetch: suspend (String) -> String = { url -> withContext(Dispatchers.IO) { open(url).inputStream.use { it.reader().readText() } } }

    suspend fun look() {
        val now = android.os.SystemClock.elapsedRealtime()
        if (BuildConfig.DEBUG || state != UpdateState.None || lookedAt?.let { now - it < LOOK_AGAIN_MILLIS } == true) return
        lookedAt = now
        check(BuildConfig.VERSION_CODE)
    }

    internal suspend fun check(installed: Int) {
        val build = quietly { newestBuild(fetch(RELEASE_URL)) } ?: return
        if (build.number > installed) state = UpdateState.Ready(build)
    }

    /** False when Android first wants him to allow installs from Parlance. Its settings page is open then. */
    suspend fun update(build: NewBuild): Boolean {
        if (state is UpdateState.Downloading) return true
        if (!context.packageManager.canRequestPackageInstalls()) {
            val page = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.fromParts("package", context.packageName, null))
            quietly { context.startActivity(page.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            return false
        }
        state = UpdateState.Downloading(build, 0)
        val file = File(context.cacheDir, "update.apk")
        val started = try {
            quietly {
                download(build, file)
                require(isNewerParlance(file))
                withContext(Dispatchers.IO) { install(file) }
                true
            }
        } catch (cancelled: CancellationException) {
            state = UpdateState.Ready(build)
            throw cancelled
        } finally {
            file.delete()
        }
        state = if (started == true) UpdateState.Installing(build) else UpdateState.Failed(build)
        return true
    }

    /** Android didn't install it: he said no, or it was refused. */
    internal fun onNotInstalled() {
        (state as? UpdateState.Installing)?.let { state = UpdateState.Failed(it.build) }
    }

    private fun open(url: String): HttpsURLConnection {
        val connection = URL(url).openConnection() as HttpsURLConnection
        connection.connectTimeout = 15_000
        connection.readTimeout = 30_000
        if (connection.responseCode != 200) throw IOException("The release page didn't answer.")
        return connection
    }

    private suspend fun download(build: NewBuild, file: File) = withContext(Dispatchers.IO) {
        val digest = MessageDigest.getInstance("SHA-256")
        var done = 0L
        open(build.url).inputStream.use { input ->
            file.outputStream().use { output ->
                val buffer = ByteArray(256 * 1024)
                while (true) {
                    ensureActive()
                    val read = input.read(buffer)
                    if (read < 0) break
                    done += read
                    if (done > build.size) throw IOException("The file is bigger than listed.")
                    digest.update(buffer, 0, read)
                    output.write(buffer, 0, read)
                    val percent = (done * 100 / build.size).toInt()
                    withContext(Dispatchers.Main) { state = UpdateState.Downloading(build, percent) }
                }
            }
        }
        val found = digest.digest().joinToString("") { "%02x".format(it) }
        if (done != build.size || found != build.sha256) throw IOException("The file isn't the one listed.")
    }

    private fun isNewerParlance(file: File): Boolean {
        val found = context.packageManager.getPackageArchiveInfo(file.path, 0) ?: return false
        return found.packageName == context.packageName && found.longVersionCode > BuildConfig.VERSION_CODE
    }

    private fun install(file: File) {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        params.setAppPackageName(context.packageName)
        val id = installer.createSession(params)
        installer.openSession(id).use { session ->
            session.openWrite("Parlance", 0, file.length()).use { output ->
                file.inputStream().use { it.copyTo(output) }
                session.fsync(output)
            }
            // Android adds its own answer to this Intent, which only Parlance's own receiver gets.
            val mutable = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
            val answer = Intent(context, UpdateReceiver::class.java)
            session.commit(PendingIntent.getBroadcast(context, id, answer, PendingIntent.FLAG_UPDATE_CURRENT or mutable).intentSender)
        }
    }

    private inline fun <T> quietly(work: () -> T): T? = try {
        work()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        null
    }

    private companion object {
        const val LOOK_AGAIN_MILLIS = 6 * 3_600_000L
    }
}
