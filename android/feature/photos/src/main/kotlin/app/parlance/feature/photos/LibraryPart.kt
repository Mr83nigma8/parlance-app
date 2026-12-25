package app.parlance.feature.photos

import android.graphics.Bitmap
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.parlance.core.designsystem.adaptive.PaneLayout
import app.parlance.core.designsystem.adaptive.currentPaneLayout
import app.parlance.core.photolib.Category
import app.parlance.core.photolib.Photo

/** The library, with the open photo beside it when there's room and in its place when there isn't. */
@Composable
internal fun LibraryPart(
    viewModel: PhotosViewModel,
    grid: LazyGridState,
    onAddTo: (Category) -> Unit,
    onEdit: ((String) -> Unit)?,
) {
    val open = viewModel.selected
    if (open == null) {
        LibraryGrid(viewModel, grid, onAddTo, Modifier.fillMaxSize())
    } else if (currentPaneLayout() == PaneLayout.TWO_PANE) {
        Row(modifier = Modifier.fillMaxSize()) {
            LibraryGrid(viewModel, grid, onAddTo, Modifier.weight(1f).fillMaxHeight())
            VerticalDivider()
            PhotoPage(viewModel, open, onEdit, Modifier.weight(1f).fillMaxHeight())
        }
    } else {
        PhotoPage(viewModel, open, onEdit, Modifier.fillMaxSize())
    }
}

@Composable
private fun LibraryGrid(viewModel: PhotosViewModel, grid: LazyGridState, onAddTo: (Category) -> Unit, modifier: Modifier) {
    val library = viewModel.data.library
    var naming by remember { mutableStateOf(false) }
    PhotoGrid(minCell = 104.dp, state = grid, modifier = modifier) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Text(
                text = stringResource(R.string.photos_privacy),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        library.categories.forEachIndexed { place, category ->
            val photos = library.photos(category)
            item(key = "category-$place", span = { GridItemSpan(maxLineSpan) }) {
                CategoryHeader(viewModel, place, category, photos.size, onAddTo)
            }
            itemsIndexed(photos, key = { _, photo -> "$place-${photo.ref.id}" }) { index, photo ->
                LibraryPhoto(viewModel, category, photo, index, Modifier.testTag(PhotosTags.photo(place, index)))
            }
        }
        item(span = { GridItemSpan(maxLineSpan) }) {
            Row {
                TextButton(onClick = { naming = true }, modifier = Modifier.testTag(PhotosTags.NEW_CATEGORY)) {
                    Text(stringResource(R.string.photos_new_category))
                }
            }
        }
    }
    if (naming) {
        NewCategoryDialog(
            onSave = {
                naming = false
                viewModel.onAddCategory(it)
            },
            onDismiss = { naming = false },
        )
    }
}

@Composable
private fun CategoryHeader(viewModel: PhotosViewModel, place: Int, category: Category, count: Int, onAddTo: (Category) -> Unit) {
    val limit = viewModel.data.library.limit(category) ?: 0
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = category.title(),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.semantics { heading() },
            )
            Text(
                text = stringResource(R.string.photos_count, count, limit),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (count < limit) {
            OutlinedButton(
                onClick = { onAddTo(category) },
                enabled = viewModel.work == null,
                modifier = Modifier.testTag(PhotosTags.addTo(place)),
            ) {
                Text(stringResource(R.string.photos_add))
            }
        } else if (limit < PhotosViewModel.MOST_IN_CATEGORY) {
            TextButton(onClick = { viewModel.onMakeRoom(category) }) {
                Text(stringResource(R.string.photos_make_room, PhotosViewModel.MOST_IN_CATEGORY))
            }
        }
    }
}

@Composable
private fun LibraryPhoto(viewModel: PhotosViewModel, category: Category, photo: Photo, index: Int, modifier: Modifier) {
    val id = photo.ref.id
    Column(modifier = modifier.clickable { viewModel.onSelect(id, category) }) {
        SavedThumbnail(
            id = id,
            viewModel = viewModel,
            description = stringResource(R.string.photos_photo_in, index + 1, category.title()),
            modifier = Modifier.fillMaxWidth().aspectRatio(1f),
        )
        val marks = listOfNotNull(
            if (id == viewModel.data.library.primaryId) stringResource(R.string.photos_mark_main) else null,
            if (photo.favorite) stringResource(R.string.photos_mark_favorite) else null,
        )
        if (marks.isNotEmpty()) Text(text = marks.joinToString(" · "), style = MaterialTheme.typography.labelMedium)
    }
}

/** One photo, large, with everything he can do with it. */
@Composable
private fun PhotoPage(viewModel: PhotosViewModel, open: SelectedPhoto, onEdit: ((String) -> Unit)?, modifier: Modifier) {
    val library = viewModel.data.library
    val photo = library.photo(open.id) ?: return
    Column(
        modifier = modifier.verticalScroll(rememberScrollState()).padding(16.dp).testTag(PhotosTags.DETAIL),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        TextButton(onClick = viewModel::onCloseSelected, modifier = Modifier.testTag(PhotosTags.DETAIL_CLOSE)) {
            Text(stringResource(R.string.photos_close))
        }
        key(open.id) {
            val picture by produceState<Bitmap?>(null, open.id) { value = viewModel.picture(open.id) }
            Picture(
                bitmap = picture,
                description = stringResource(R.string.photos_open_photo),
                scale = ContentScale.Fit,
                modifier = Modifier.fillMaxWidth().height(320.dp),
            )
        }
        Text(
            text = stringResource(R.string.photos_in_categories, library.categoriesOf(open.id).map { it.title() }.joinToString()),
            style = MaterialTheme.typography.bodyMedium,
        )
        viewModel.data.checks[open.id]?.let { CheckSummary(it, nearCopy = false) }
        PhotoActions(viewModel, open, photo, onEdit)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PhotoActions(viewModel: PhotosViewModel, open: SelectedPhoto, photo: Photo, onEdit: ((String) -> Unit)?) {
    val library = viewModel.data.library
    val categories = library.categories
    val isMain = library.primaryId == open.id
    val inCategory = library.photos(open.category)
    val place = inCategory.indexOfFirst { it.ref.id == open.id }
    val filed = library.categoriesOf(open.id)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = { viewModel.onMainPhoto(open.id) }, modifier = Modifier.testTag(PhotosTags.MAIN)) {
            Text(stringResource(if (isMain) R.string.photos_not_main else R.string.photos_make_main))
        }
        if (onEdit != null) {
            OutlinedButton(onClick = { onEdit(open.id) }, modifier = Modifier.testTag(PhotosTags.EDIT)) {
                Text(stringResource(R.string.photos_edit))
            }
        }
        OutlinedButton(onClick = { viewModel.onFavorite(open.id) }, modifier = Modifier.testTag(PhotosTags.FAVORITE)) {
            Text(stringResource(if (photo.favorite) R.string.photos_not_favorite else R.string.photos_favorite))
        }
        OutlinedButton(
            onClick = { viewModel.onReorder(-1) },
            enabled = place > 0,
            modifier = Modifier.testTag(PhotosTags.EARLIER),
        ) {
            Text(stringResource(R.string.photos_earlier))
        }
        OutlinedButton(
            onClick = { viewModel.onReorder(1) },
            enabled = place in 0 until inCategory.lastIndex,
            modifier = Modifier.testTag(PhotosTags.LATER),
        ) {
            Text(stringResource(R.string.photos_later))
        }
        CategoryMenu(
            label = stringResource(R.string.photos_move),
            categories = categories,
            offered = categories.indices.filter { categories[it] != open.category },
            tag = PhotosTags.MOVE,
            onChoose = viewModel::onMove,
        )
        CategoryMenu(
            label = stringResource(R.string.photos_also_show_in),
            categories = categories,
            offered = categories.indices.filter { categories[it] !in filed },
            tag = PhotosTags.ALSO_SHOW_IN,
            onChoose = viewModel::onAlsoShowIn,
        )
        TextButton(onClick = viewModel::onRemove, modifier = Modifier.testTag(PhotosTags.REMOVE)) {
            Text(stringResource(R.string.photos_remove), color = MaterialTheme.colorScheme.error)
        }
    }
    Text(
        text = stringResource(R.string.photos_remove_note),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/** The name he's typing is never put in saved state. */
@Composable
private fun NewCategoryDialog(onSave: (String) -> Unit, onDismiss: () -> Unit) {
    var name by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.photos_new_category)) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text(stringResource(R.string.photos_new_category_name)) },
                singleLine = true,
                modifier = Modifier.testTag(PhotosTags.NEW_CATEGORY_NAME),
            )
        },
        confirmButton = {
            TextButton(onClick = { onSave(name) }, enabled = name.isNotBlank(), modifier = Modifier.testTag(PhotosTags.NEW_CATEGORY_SAVE)) {
                Text(stringResource(R.string.photos_new_category_save))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.photos_cancel)) } },
    )
}
