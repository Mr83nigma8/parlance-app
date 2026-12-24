package app.parlance.feature.photos

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import app.parlance.core.gateway.GeminiProblem
import app.parlance.core.photolib.Category
import app.parlance.core.photolib.CategoryType

/** Test tags for the photos screen. */
object PhotosTags {
    const val BACK = "photos_back"
    const val GRID = "photos_grid"
    const val NOTICE = "photos_notice"
    const val UNDO = "photos_undo"
    const val CANCEL = "photos_cancel"
    const val OPEN_SETTINGS = "photos_open_settings"
    const val DETAIL = "photos_detail"
    const val DETAIL_CLOSE = "photos_detail_close"
    const val FAVORITE = "photos_favorite"
    const val MAIN = "photos_main"
    const val EARLIER = "photos_earlier"
    const val LATER = "photos_later"
    const val MOVE = "photos_move"
    const val ALSO_SHOW_IN = "photos_also_show_in"
    const val REMOVE = "photos_remove"
    const val NEW_CATEGORY = "photos_new_category"
    const val NEW_CATEGORY_NAME = "photos_new_category_name"
    const val NEW_CATEGORY_SAVE = "photos_new_category_save"
    const val SCAN = "photos_scan"
    const val PHOTO_ACCESS = "photos_photo_access"
    const val CHOOSE_TO_CHECK = "photos_choose_to_check"
    const val ADD_CHOSEN = "photos_add_chosen"
    const val FORGET_CHECKED = "photos_forget_checked"
    const val TICK_UNRATED = "photos_tick_unrated"
    const val RATE = "photos_rate"
    const val SAVE_LINEUP = "photos_save_lineup"

    internal fun tab(tab: PhotosTab): String = "photos_tab_${tab.name}"

    /** Tags use a category's place, never a name he typed. */
    fun addTo(category: Int): String = "photos_add_to_$category"

    fun photo(category: Int, place: Int): String = "photos_photo_${category}_$place"

    fun menuCategory(place: Int): String = "photos_menu_category_$place"

    fun candidate(place: Int): String = "photos_candidate_$place"

    fun rate(place: Int): String = "photos_rate_$place"

    fun slots(count: Int): String = "photos_slots_$count"

    fun slot(slot: Int): String = "photos_slot_$slot"

    fun pin(slot: Int): String = "photos_pin_$slot"

    fun change(slot: Int): String = "photos_change_$slot"

    fun choice(place: Int): String = "photos_choice_$place"
}

/**
 * His photos (issue #140): the library, quality checks on the phone, Gemini's ratings and the lineup.
 * Every part is one grid that scrolls as a whole, so it works on the Galaxy Z Fold8's cover screen,
 * upright or sideways, and shows more columns on the inner screen, where an open photo sits beside
 * the library.
 */
@Composable
fun PhotosScreen(
    onBack: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: PhotosViewModel = hiltViewModel(),
) {
    LaunchedEffect(viewModel) { viewModel.open() }
    // Android's photo picker, showing pictures only: Parlance gets the ones he picks and nothing else.
    val request = remember { PickVisualMediaRequest.Builder().setMediaType(ActivityResultContracts.PickVisualMedia.ImageOnly).build() }
    val addPicker = rememberLauncherForActivityResult(
        remember { ActivityResultContracts.PickMultipleVisualMedia(PhotosViewModel.MOST_IN_CATEGORY) },
    ) { viewModel.onPickedToAdd(it) }
    val checkPicker = rememberLauncherForActivityResult(
        remember { ActivityResultContracts.PickMultipleVisualMedia(PhotosViewModel.MOST_TO_CHECK) },
    ) { viewModel.onPickedToCheck(it) }
    val addTo: (Category) -> Unit = { category ->
        viewModel.onAddTo(category)
        try {
            addPicker.launch(request)
        } catch (missing: ActivityNotFoundException) {
            viewModel.onPickerMissing()
        }
    }
    val chooseToCheck = {
        try {
            checkPicker.launch(request)
        } catch (missing: ActivityNotFoundException) {
            viewModel.onPickerMissing()
        }
    }
    // Android asks for every photo here and nowhere else. If he says no, onScan says what that means.
    val photoAccess = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { viewModel.onScan() }
    val scan = {
        if (viewModel.canScanAll()) {
            viewModel.onScan()
        } else {
            try {
                photoAccess.launch(PHOTO_PERMISSIONS)
            } catch (_: ActivityNotFoundException) {
                viewModel.onScan()
            } catch (_: SecurityException) {
                viewModel.onScan()
            }
        }
    }
    // A scan pauses when the phone sleeps, so the screen stays on for it.
    val view = LocalView.current
    val scanning = viewModel.work?.kind == WorkKind.SCANNING
    DisposableEffect(view, scanning) {
        view.keepScreenOn = scanning
        onDispose { view.keepScreenOn = false }
    }
    BackHandler(enabled = viewModel.tab != PhotosTab.LIBRARY || viewModel.selected != null) { viewModel.onBack() }
    // Each part keeps its place while he looks at another, and through folding.
    val scroll = PhotosTab.entries.associateWith { rememberLazyGridState() }

    Column(modifier = modifier.fillMaxSize().safeDrawingPadding()) {
        TopBar(onBack = { if (!viewModel.onBack()) onBack() })
        when (viewModel.access) {
            PhotosAccess.OPENING -> LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            PhotosAccess.LOCKED -> Text(
                text = stringResource(R.string.photos_locked),
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.padding(16.dp),
            )
            PhotosAccess.OPEN -> {
                Tabs(viewModel)
                Status(viewModel, onOpenSettings)
                val grid = scroll.getValue(viewModel.tab)
                when (viewModel.tab) {
                    PhotosTab.LIBRARY -> LibraryPart(viewModel, grid, addTo)
                    PhotosTab.CHECK -> CheckPart(viewModel, grid, scan, chooseToCheck)
                    PhotosTab.RATINGS -> RatingsPart(viewModel, grid)
                    PhotosTab.LINEUP -> LineupPart(viewModel, grid)
                }
            }
        }
    }
}

@Composable
private fun TopBar(onBack: () -> Unit) {
    Row(modifier = Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onBack, modifier = Modifier.testTag(PhotosTags.BACK)) {
            Icon(painterResource(R.drawable.photos_ic_back), contentDescription = stringResource(R.string.photos_back))
        }
        Text(
            text = stringResource(R.string.photos_title),
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.weight(1f).semantics { heading() },
        )
    }
}

@Composable
private fun Tabs(viewModel: PhotosViewModel) {
    Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        PhotosTab.entries.forEach { tab ->
            FilterChip(
                selected = viewModel.tab == tab,
                onClick = { viewModel.onTab(tab) },
                label = {
                    Text(
                        stringResource(
                            when (tab) {
                                PhotosTab.LIBRARY -> R.string.photos_tab_library
                                PhotosTab.CHECK -> R.string.photos_tab_check
                                PhotosTab.RATINGS -> R.string.photos_tab_ratings
                                PhotosTab.LINEUP -> R.string.photos_tab_lineup
                            },
                        ),
                    )
                },
                modifier = Modifier.testTag(PhotosTags.tab(tab)),
            )
        }
    }
}

@Composable
private fun scanMessage(work: Work): String {
    val left = pluralStringResource(R.plurals.photos_scan_left, work.remaining, work.remaining)
    val seconds = work.secondsLeft ?: return left
    val estimate = when {
        seconds < 60 -> stringResource(R.string.photos_scan_seconds, seconds)
        seconds < 3600 -> stringResource(R.string.photos_scan_minutes, (seconds + 59) / 60)
        else -> stringResource(R.string.photos_scan_hours, (seconds + 3599) / 3600)
    }
    return stringResource(R.string.photos_scan_estimate, left, estimate)
}

@Composable
internal fun WorkProgress(work: Work, onCancel: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = if (work.kind == WorkKind.SCANNING && work.all > 0) scanMessage(work) else stringResource(
                    when (work.kind) {
                        WorkKind.ADDING -> R.string.photos_adding
                        WorkKind.CHECKING -> R.string.photos_checking
                        WorkKind.SCANNING -> R.string.photos_scan_starting
                        WorkKind.RATING -> R.string.photos_rating
                        WorkKind.SAVING_TO_GALLERY -> R.string.photos_saving
                    },
                    work.done + 1,
                    work.all,
                ),
                style = MaterialTheme.typography.bodyMedium,
            )
            LinearProgressIndicator(progress = { work.done.toFloat() / maxOf(1, work.all) }, modifier = Modifier.fillMaxWidth())
        }
        OutlinedButton(onClick = onCancel, modifier = Modifier.testTag(PhotosTags.CANCEL)) {
            Text(stringResource(R.string.photos_cancel))
        }
    }
}

/** What's running, what just happened, and Undo: always in view above the photos. */
@Composable
private fun Status(viewModel: PhotosViewModel, onOpenSettings: () -> Unit) {
    val work = viewModel.work
    val notice = viewModel.notice
    val undo = viewModel.undo
    if (work == null && notice == null && undo == null) return
    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        if (work != null) {
            WorkProgress(work, viewModel::onCancel)
        }
        if (notice != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = noticeText(notice),
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (notice.isGood()) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                    modifier = Modifier
                        .weight(1f)
                        .padding(vertical = 8.dp)
                        .semantics { liveRegion = LiveRegionMode.Polite }
                        .testTag(PhotosTags.NOTICE),
                )
                if (notice is PhotosNotice.Gemini && notice.problem.fixedInSettings()) {
                    TextButton(onClick = onOpenSettings, modifier = Modifier.testTag(PhotosTags.OPEN_SETTINGS)) {
                        Text(stringResource(R.string.photos_open_settings))
                    }
                }
            }
        }
        if (notice == PhotosNotice.NeedsAccess || (notice is PhotosNotice.Scanned && notice.onlySome)) {
            val context = LocalContext.current
            TextButton(onClick = { openAppSettings(context) }, modifier = Modifier.testTag(PhotosTags.PHOTO_ACCESS)) {
                Text(stringResource(R.string.photos_open_access))
            }
        }
        if (undo != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = stringResource(if (undo == UndoOffer.REMOVED) R.string.photos_removed else R.string.photos_moved),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
                )
                TextButton(onClick = viewModel::onUndo, modifier = Modifier.testTag(PhotosTags.UNDO)) {
                    Text(stringResource(R.string.photos_undo))
                }
            }
        }
    }
}

/** Parlance's page in Android's settings, where he can change which photos it may read. */
private fun openAppSettings(context: Context) {
    try {
        context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)))
    } catch (missing: ActivityNotFoundException) {
        // The notice above already says where to go.
    }
}

/** The grid every part uses: as many columns of at least [minCell] as fit. */
@Composable
internal fun PhotoGrid(minCell: Dp, state: LazyGridState, modifier: Modifier = Modifier, content: LazyGridScope.() -> Unit) {
    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = minCell),
        state = state,
        modifier = modifier.testTag(PhotosTags.GRID),
        contentPadding = PaddingValues(16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        content = content,
    )
}

/** One of his saved photos. A plain square shows until it's decrypted, or if it can't be. */
@Composable
internal fun SavedThumbnail(id: String, viewModel: PhotosViewModel, description: String?, modifier: Modifier = Modifier) {
    val picture by produceState<Bitmap?>(null, id) { value = viewModel.thumbnail(id) }
    Picture(picture, description, ContentScale.Crop, modifier)
}

@Composable
internal fun Picture(bitmap: Bitmap?, description: String?, scale: ContentScale, modifier: Modifier = Modifier) {
    if (bitmap == null) {
        val labelled = if (description != null) modifier.semantics { contentDescription = description } else modifier
        Box(modifier = labelled.background(MaterialTheme.colorScheme.surfaceVariant))
    } else {
        val image = remember(bitmap) { bitmap.asImageBitmap() }
        Image(bitmap = image, contentDescription = description, contentScale = scale, modifier = modifier)
    }
}

/** A button that opens the list of categories. [offered] are their places in [categories]. */
@Composable
internal fun CategoryMenu(
    label: String,
    categories: List<Category>,
    offered: List<Int>,
    tag: String,
    enabled: Boolean = true,
    onChoose: (Category) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick = { open = true }, enabled = enabled && offered.isNotEmpty(), modifier = Modifier.testTag(tag)) { Text(label) }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            offered.forEach { place ->
                val category = categories[place]
                DropdownMenuItem(
                    text = { Text(category.title()) },
                    onClick = {
                        open = false
                        onChoose(category)
                    },
                    modifier = Modifier.testTag(PhotosTags.menuCategory(place)),
                )
            }
        }
    }
}

@Composable
internal fun Category.title(): String = when (type) {
    CategoryType.PRIMARY -> stringResource(R.string.photos_category_main)
    CategoryType.EVERYDAY -> stringResource(R.string.photos_category_everyday)
    CategoryType.FULL_BODY -> stringResource(R.string.photos_category_full_body)
    CategoryType.HOBBIES -> stringResource(R.string.photos_category_hobbies)
    CategoryType.TRAVEL -> stringResource(R.string.photos_category_travel)
    CategoryType.SPORTS_FITNESS -> stringResource(R.string.photos_category_sports)
    CategoryType.PETS -> stringResource(R.string.photos_category_pets)
    CategoryType.OUTDOORS -> stringResource(R.string.photos_category_outdoors)
    CategoryType.PROFESSIONAL_FORMAL -> stringResource(R.string.photos_category_formal)
    CategoryType.SOCIAL -> stringResource(R.string.photos_category_social)
    CategoryType.VIBE -> stringResource(R.string.photos_category_vibe)
    CategoryType.CUSTOM -> name.orEmpty()
}

private fun PhotosNotice.isGood(): Boolean = when (this) {
    is PhotosNotice.Added -> leftOut == 0 && unreadable == 0
    is PhotosNotice.Rated -> missed == 0
    is PhotosNotice.Scanned -> suggested > 0 && unreadable == 0 && !onlySome
    is PhotosNotice.SavedToGallery -> saved == asked
    else -> false
}

@Composable
private fun noticeText(notice: PhotosNotice): String = when (notice) {
    PhotosNotice.NoPicker -> stringResource(R.string.photos_no_picker)
    PhotosNotice.NotSaved -> stringResource(R.string.photos_not_saved)
    PhotosNotice.CategoryFull -> stringResource(R.string.photos_category_full)
    PhotosNotice.AlreadyThere -> stringResource(R.string.photos_already_there)
    PhotosNotice.CategoryExists -> stringResource(R.string.photos_category_exists)
    is PhotosNotice.Added -> listOfNotNull(
        pluralStringResource(R.plurals.photos_added, notice.added, notice.added),
        if (notice.leftOut > 0) pluralStringResource(R.plurals.photos_no_room, notice.leftOut, notice.leftOut) else null,
        if (notice.unreadable > 0) pluralStringResource(R.plurals.photos_unreadable, notice.unreadable, notice.unreadable) else null,
    ).joinToString(" ")
    PhotosNotice.NeedsAccess -> stringResource(R.string.photos_needs_access)
    PhotosNotice.NotListed -> stringResource(R.string.photos_not_listed)
    is PhotosNotice.Scanned -> listOfNotNull(
        pluralStringResource(R.plurals.photos_scanned, notice.photos, notice.photos),
        if (notice.suggested == 0) stringResource(R.string.photos_scan_nothing) else null,
        if (notice.unreadable > 0) pluralStringResource(R.plurals.photos_unreadable, notice.unreadable, notice.unreadable) else null,
        if (notice.onlySome) stringResource(R.string.photos_only_some) else null,
    ).joinToString(" ")
    is PhotosNotice.Checked -> listOfNotNull(
        if (notice.leftOut > 0) stringResource(R.string.photos_check_limit, PhotosViewModel.MOST_TO_CHECK) else null,
        if (notice.unreadable > 0) pluralStringResource(R.plurals.photos_unreadable, notice.unreadable, notice.unreadable) else null,
    ).joinToString(" ")
    is PhotosNotice.Rated -> listOfNotNull(
        pluralStringResource(R.plurals.photos_rated, notice.rated, notice.rated),
        if (notice.missed > 0) pluralStringResource(R.plurals.photos_not_rated, notice.missed, notice.missed) else null,
    ).joinToString(" ")
    is PhotosNotice.SavedToGallery ->
        if (notice.saved == notice.asked) {
            pluralStringResource(R.plurals.photos_saved_to_gallery, notice.saved, notice.saved)
        } else {
            stringResource(R.string.photos_saved_some, notice.saved, notice.asked)
        }
    is PhotosNotice.Gemini -> problemText(notice.problem)
}

@Composable
private fun problemText(problem: GeminiProblem): String = when (problem) {
    GeminiProblem.NoKey -> stringResource(R.string.photos_problem_no_key)
    GeminiProblem.KeyUnreadable -> stringResource(R.string.photos_problem_key_unreadable)
    GeminiProblem.KeyRejected -> stringResource(R.string.photos_problem_key_rejected)
    is GeminiProblem.DailyLimitReached -> stringResource(R.string.photos_problem_daily_limit, problem.limit)
    GeminiProblem.QuotaExhausted -> stringResource(R.string.photos_problem_quota)
    GeminiProblem.NoConnection -> stringResource(R.string.photos_problem_no_connection)
    GeminiProblem.NeedsUpdate -> stringResource(R.string.photos_problem_needs_update)
    GeminiProblem.Blocked -> stringResource(R.string.photos_problem_blocked)
    GeminiProblem.Unavailable -> stringResource(R.string.photos_problem_unavailable)
}

private fun GeminiProblem.fixedInSettings(): Boolean = when (this) {
    GeminiProblem.NoKey, GeminiProblem.KeyUnreadable, GeminiProblem.KeyRejected, is GeminiProblem.DailyLimitReached -> true
    else -> false
}
