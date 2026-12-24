package app.parlance.feature.keyboardrules

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.Drawable
import android.os.Build
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import app.parlance.core.keyboardprefs.PackageNames
import app.parlance.core.keyboardprefs.SensitiveAppCategory
import app.parlance.core.keyboardprefs.SensitiveAppClassifier
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** One launcher app discovered via Android's `<queries>` manifest entry. */
internal data class InstalledAppInfo(
    val packageName: String,
    val label: String,
    val icon: ImageBitmap? = null,
    val defaultSensitiveCategory: SensitiveAppCategory? = SensitiveAppClassifier.classify(packageName),
) {
    override fun toString(): String =
        "InstalledAppInfo(sensitive=${defaultSensitiveCategory != null}, hasIcon=${icon != null})"
}

/** Discovers launcher apps without requesting `QUERY_ALL_PACKAGES`. */
internal interface InstalledAppLister {
    suspend fun listLauncherApps(): List<InstalledAppInfo>
}

internal class AndroidInstalledAppLister(
    private val context: Context,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) : InstalledAppLister {

    override suspend fun listLauncherApps(): List<InstalledAppInfo> = withContext(io) {
        val pm = context.packageManager
        val ownPackage = PackageNames.normalizeOrNull(context.packageName)
        val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val resolved = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.queryIntentActivities(launcherIntent, PackageManager.ResolveInfoFlags.of(0L))
            } else {
                @Suppress("DEPRECATION")
                pm.queryIntentActivities(launcherIntent, 0)
            }
        } catch (_: LinkageError) {
            emptyList()
        } catch (_: Exception) {
            emptyList()
        }

        val byPackage = LinkedHashMap<String, InstalledAppInfo>()
        for (info in resolved) {
            val rawPkg = info.activityInfo?.packageName ?: continue
            val normalizedPkg = PackageNames.normalizeOrNull(rawPkg) ?: continue
            if (normalizedPkg == ownPackage || normalizedPkg in byPackage) continue

            val label = try {
                info.loadLabel(pm)?.toString()?.trim().orEmpty().ifEmpty { normalizedPkg }
            } catch (_: Exception) {
                normalizedPkg
            }
            val icon = try {
                info.loadIcon(pm)?.let(::renderIconBitmap)
            } catch (_: LinkageError) {
                null
            } catch (_: Exception) {
                null
            }
            byPackage[normalizedPkg] = InstalledAppInfo(
                packageName = normalizedPkg,
                label = label,
                icon = icon,
                defaultSensitiveCategory = SensitiveAppClassifier.classify(normalizedPkg),
            )
        }
        byPackage.values.sortedWith(
            compareBy<InstalledAppInfo> { it.label.lowercase() }.thenBy { it.packageName },
        )
    }

    private fun renderIconBitmap(drawable: Drawable): ImageBitmap? {
        val size = ICON_PX
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        drawable.setBounds(0, 0, size, size)
        drawable.draw(canvas)
        return bitmap.asImageBitmap()
    }

    override fun toString(): String = "AndroidInstalledAppLister"

    private companion object {
        const val ICON_PX = 96
    }
}
