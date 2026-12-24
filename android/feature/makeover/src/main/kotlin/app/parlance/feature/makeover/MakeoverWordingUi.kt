package app.parlance.feature.makeover

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.parlance.core.gateway.GeminiProblem
import app.parlance.core.makeover.PhotoCategory
import kotlin.math.roundToInt

/** Test tags for Gemini wording suggestions and connected photo lineup in `:feature:makeover` (issue #190). */
internal object MakeoverWordingTags {
    const val BIO_SUGGEST_BUTTON = "makeover_bio_suggest_button"
    const val PREVIEW_CARD = "makeover_gemini_preview_card"
    const val PREVIEW_SEND = "makeover_gemini_preview_send"
    const val PREVIEW_CANCEL = "makeover_gemini_preview_cancel"
    const val CONNECTED_PHOTOS_CARD = "makeover_connected_photos_card"
    const val CONNECTED_PHOTOS_REFRESH = "makeover_connected_photos_refresh"

    fun promptSuggestButton(index: Int): String = "makeover_prompt_suggest_$index"
    fun resultCard(tagKey: String): String = "makeover_wording_result_$tagKey"
    fun optionUseButton(tagKey: String, optionIndex: Int): String =
        "makeover_wording_${tagKey}_use_$optionIndex"

    fun questionsBox(tagKey: String): String = "makeover_wording_${tagKey}_questions"
    fun resultDismiss(tagKey: String): String = "makeover_wording_${tagKey}_dismiss"
}

/**
 * "Suggest better wording" button + first-request disclosure preview + Gemini options / clarifying
 * questions / plain-language error card for either the bio or one prompt answer (issue #190).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SuggestWordingSection(
    target: WordingTarget,
    tagKey: String,
    buttonTag: String,
    enabled: Boolean,
    pendingPreview: PendingWordingPreview?,
    state: WordingSuggestionState?,
    onRequest: () -> Unit,
    onConfirmSend: () -> Unit,
    onCancelPreview: () -> Unit,
    onUseOption: (String) -> Unit,
    onDismissResult: () -> Unit,
) {
    val isLoading = state is WordingSuggestionState.Loading
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        OutlinedButton(
            onClick = onRequest,
            enabled = enabled && !isLoading,
            modifier = Modifier.testTag(buttonTag),
        ) {
            Text(
                stringResource(
                    if (isLoading) {
                        R.string.makeover_suggest_loading
                    } else {
                        R.string.makeover_suggest_button
                    },
                ),
            )
        }

        if (pendingPreview != null && pendingPreview.target == target) {
            OutlinedCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag(MakeoverWordingTags.PREVIEW_CARD),
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = stringResource(R.string.makeover_preview_heading),
                        style = MaterialTheme.typography.titleSmall,
                        modifier = Modifier.semantics { heading() },
                    )
                    Text(
                        text = stringResource(R.string.makeover_preview_body),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                text = stringResource(
                                    R.string.makeover_preview_meta,
                                    pendingPreview.appName,
                                    pendingPreview.characterLimit,
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            pendingPreview.promptQuestion?.let { question ->
                                Text(
                                    text = stringResource(R.string.makeover_preview_question, question),
                                    style = MaterialTheme.typography.labelMedium,
                                )
                            }
                            Text(
                                text = pendingPreview.draftText,
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                    }
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Button(
                            onClick = onConfirmSend,
                            modifier = Modifier.testTag(MakeoverWordingTags.PREVIEW_SEND),
                        ) {
                            Text(stringResource(R.string.makeover_preview_send))
                        }
                        TextButton(
                            onClick = onCancelPreview,
                            modifier = Modifier.testTag(MakeoverWordingTags.PREVIEW_CANCEL),
                        ) {
                            Text(stringResource(R.string.makeover_cancel))
                        }
                    }
                }
            }
        }

        when (state) {
            null -> Unit
            WordingSuggestionState.Loading -> {
                Text(
                    text = stringResource(R.string.makeover_suggest_loading),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            is WordingSuggestionState.Ready -> {
                OutlinedCard(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag(MakeoverWordingTags.resultCard(tagKey)),
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = stringResource(R.string.makeover_suggest_results_heading),
                                style = MaterialTheme.typography.titleSmall,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(
                                onClick = onDismissResult,
                                modifier = Modifier.testTag(MakeoverWordingTags.resultDismiss(tagKey)),
                            ) {
                                Text(stringResource(R.string.makeover_notice_dismiss))
                            }
                        }

                        if (state.options.isNotEmpty()) {
                            state.options.forEachIndexed { idx, option ->
                                Surface(
                                    color = MaterialTheme.colorScheme.surfaceContainer,
                                    shape = MaterialTheme.shapes.small,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Column(
                                        modifier = Modifier.padding(10.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Text(
                                            text = option.text,
                                            style = MaterialTheme.typography.bodyMedium,
                                        )
                                        Text(
                                            text = stringResource(R.string.makeover_suggest_why, option.why),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                        OutlinedButton(
                                            onClick = { onUseOption(option.text) },
                                            modifier = Modifier.testTag(
                                                MakeoverWordingTags.optionUseButton(tagKey, idx),
                                            ),
                                        ) {
                                            Text(stringResource(R.string.makeover_suggest_use))
                                        }
                                    }
                                }
                            }
                        }

                        if (state.questions.isNotEmpty()) {
                            if (state.options.isNotEmpty()) HorizontalDivider()
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag(MakeoverWordingTags.questionsBox(tagKey)),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Text(
                                    text = stringResource(R.string.makeover_suggest_questions_heading),
                                    style = MaterialTheme.typography.labelLarge,
                                )
                                Text(
                                    text = stringResource(R.string.makeover_suggest_questions_note),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                state.questions.forEach { q ->
                                    Text(
                                        text = "• $q",
                                        style = MaterialTheme.typography.bodySmall,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            is WordingSuggestionState.Failed -> {
                OutlinedCard(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag(MakeoverWordingTags.resultCard(tagKey)),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = geminiProblemText(state.problem),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(
                            onClick = onDismissResult,
                            modifier = Modifier.testTag(MakeoverWordingTags.resultDismiss(tagKey)),
                        ) {
                            Text(stringResource(R.string.makeover_notice_dismiss))
                        }
                    }
                }
            }
        }
    }
}

/**
 * Shown in place of the manual photo form when the coordinator has bound [ProfilePhotos] and the
 * owner has a photo lineup (issue #190). Displays only categories and quality scores — never images.
 */
@Composable
internal fun ConnectedPhotosSummaryCard(
    lineup: ProfilePhotoLineup,
    onRefresh: () -> Unit,
) {
    val avgCraft = if (lineup.slots.isNotEmpty()) {
        lineup.slots.map { it.craftScore }.average().roundToInt()
    } else {
        0
    }
    val soloCount = lineup.slots.count { it.clearSoloFace }
    val categories = lineup.slots.flatMap { it.categories }.distinct()

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(MakeoverWordingTags.CONNECTED_PHOTOS_CARD),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.makeover_connected_photos_heading),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier
                        .weight(1f)
                        .semantics { heading() },
                )
                TextButton(
                    onClick = onRefresh,
                    modifier = Modifier.testTag(MakeoverWordingTags.CONNECTED_PHOTOS_REFRESH),
                ) {
                    Text(stringResource(R.string.makeover_connected_photos_refresh))
                }
            }
            Text(
                text = stringResource(R.string.makeover_connected_photos_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = stringResource(
                    R.string.makeover_connected_photos_stats,
                    lineup.slots.size,
                    avgCraft,
                    soloCount,
                ),
                style = MaterialTheme.typography.bodyMedium,
            )
            if (categories.isNotEmpty()) {
                val labels = categories.map { coreCategoryLabel(it) }.joinToString(", ")
                Text(
                    text = stringResource(R.string.makeover_connected_photos_categories, labels),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun coreCategoryLabel(category: PhotoCategory): String = when (category) {
    PhotoCategory.PRIMARY -> stringResource(R.string.makeover_cat_primary)
    PhotoCategory.EVERYDAY -> stringResource(R.string.makeover_cat_everyday)
    PhotoCategory.FULL_BODY -> stringResource(R.string.makeover_cat_full_body)
    PhotoCategory.HOBBIES -> stringResource(R.string.makeover_cat_hobbies)
    PhotoCategory.TRAVEL -> stringResource(R.string.makeover_cat_travel)
    PhotoCategory.SPORTS_FITNESS -> stringResource(R.string.makeover_cat_sports)
    PhotoCategory.PETS -> stringResource(R.string.makeover_cat_pets)
    PhotoCategory.OUTDOORS -> stringResource(R.string.makeover_cat_outdoors)
    PhotoCategory.PROFESSIONAL_FORMAL -> stringResource(R.string.makeover_cat_formal)
    PhotoCategory.SOCIAL -> stringResource(R.string.makeover_cat_social)
    PhotoCategory.VIBE -> stringResource(R.string.makeover_cat_vibe)
    PhotoCategory.CUSTOM -> stringResource(R.string.makeover_cat_custom)
}

@Composable
private fun geminiProblemText(problem: GeminiProblem): String = when (problem) {
    GeminiProblem.NoKey -> stringResource(R.string.makeover_gemini_err_no_key)
    GeminiProblem.KeyUnreadable -> stringResource(R.string.makeover_gemini_err_key_unreadable)
    GeminiProblem.KeyRejected -> stringResource(R.string.makeover_gemini_err_key_rejected)
    is GeminiProblem.DailyLimitReached -> stringResource(R.string.makeover_gemini_err_daily_limit, problem.limit)
    GeminiProblem.QuotaExhausted -> stringResource(R.string.makeover_gemini_err_quota)
    GeminiProblem.NoConnection -> stringResource(R.string.makeover_gemini_err_no_connection)
    GeminiProblem.Blocked -> stringResource(R.string.makeover_gemini_err_blocked)
    GeminiProblem.NeedsUpdate -> stringResource(R.string.makeover_gemini_err_needs_update)
    GeminiProblem.Unavailable -> stringResource(R.string.makeover_gemini_err_unavailable)
}
