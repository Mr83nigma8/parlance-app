package app.parlance.update

import org.json.JSONException
import org.json.JSONObject

/** The newest build on the project's own release page. */
data class NewBuild(val number: Int, val url: String, val sha256: String, val size: Long)

internal const val RELEASE_URL = "https://api.github.com/repos/Mr83nigma8/parlance-app/releases/tags/parlance-latest"
private const val DOWNLOADS = "https://github.com/Mr83nigma8/parlance-app/releases/download/parlance-latest/"

/**
 * A small file published beside the app, which says which build it is. The page above answers a phone network
 * only so many times an hour, counted for everyone on it together, so it may have nothing left for him.
 */
internal const val BUILD_FILE_URL = DOWNLOADS + "parlance.json"
private const val MOST_BYTES = 300L * 1024 * 1024

/** Reads GitHub's answer. Null unless it names a build, this project's own file and that file's fingerprint. */
internal fun newestBuild(json: String): NewBuild? = try {
    val release = JSONObject(json)
    val assets = release.getJSONArray("assets")
    val apk = (0 until assets.length()).map(assets::getJSONObject).firstOrNull { it.getString("name") == "Parlance.apk" }
    apk?.let { build(release.getString("name"), it.getString("browser_download_url"), it.optString("digest"), it.getLong("size")) }
} catch (_: JSONException) {
    null
}

/** Reads the small file beside the app, by the same rules. */
internal fun publishedBuild(json: String): NewBuild? = try {
    val file = JSONObject(json)
    build(file.getString("name"), DOWNLOADS + "Parlance.apk", file.optString("digest"), file.getLong("size"))
} catch (_: JSONException) {
    null
}

private fun build(name: String, url: String, digest: String, size: Long): NewBuild? {
    val number = Regex("^Parlance build (\\d{1,9})$").find(name)?.groupValues?.get(1)?.toInt() ?: return null
    val sha256 = digest.removePrefix("sha256:")
    val trusted = url.startsWith(DOWNLOADS) && sha256.matches(Regex("[0-9a-f]{64}")) && size in 1..MOST_BYTES
    return if (trusted) NewBuild(number, url, sha256, size) else null
}
