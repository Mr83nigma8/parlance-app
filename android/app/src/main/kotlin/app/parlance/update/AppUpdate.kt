package app.parlance.update

import org.json.JSONException
import org.json.JSONObject

/** The newest build on the project's own release page. */
data class NewBuild(val number: Int, val url: String, val sha256: String, val size: Long)

internal const val RELEASE_URL = "https://api.github.com/repos/Mr83nigma8/parlance-app/releases/tags/parlance-latest"
private const val DOWNLOADS = "https://github.com/Mr83nigma8/parlance-app/releases/download/parlance-latest/"
private const val MOST_BYTES = 300L * 1024 * 1024

/** Reads GitHub's answer. Null unless it names a build, this project's own file and that file's fingerprint. */
internal fun newestBuild(json: String): NewBuild? = try {
    val release = JSONObject(json)
    val number = Regex("^Parlance build (\\d{1,9})$").find(release.getString("name"))?.groupValues?.get(1)?.toInt()
    val assets = release.getJSONArray("assets")
    val apk = (0 until assets.length()).map(assets::getJSONObject).firstOrNull { it.getString("name") == "Parlance.apk" }
    val url = apk?.getString("browser_download_url")
    val digest = apk?.optString("digest").orEmpty().removePrefix("sha256:")
    val size = apk?.getLong("size") ?: 0
    if (number == null || url == null || !url.startsWith(DOWNLOADS) || !digest.matches(Regex("[0-9a-f]{64}")) || size !in 1..MOST_BYTES) {
        null
    } else {
        NewBuild(number, url, digest, size)
    }
} catch (_: JSONException) {
    null
}
