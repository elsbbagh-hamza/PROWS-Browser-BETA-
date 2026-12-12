package com.example.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.repository.PrivacyPreferences
import com.example.model.AiUiState
import com.example.model.SearchBundle
import com.example.model.SearchCategory
import com.example.model.SearchUiState
import com.example.viewmodel.SearchViewModel

@Composable
fun ProwsAiScreen(
    viewModel: SearchViewModel,
    modifier: Modifier = Modifier,
) {
    val queryInput by viewModel.queryInput.collectAsStateWithLifecycle()
    val selectedCategory by viewModel.selectedCategory.collectAsStateWithLifecycle()
    val searchUiState by viewModel.searchUiState.collectAsStateWithLifecycle()
    val aiUiState by viewModel.aiUiState.collectAsStateWithLifecycle()
    val followUpInput by viewModel.followUpInput.collectAsStateWithLifecycle()
    val privacyPrefs by viewModel.privacyPreferences.collectAsStateWithLifecycle()
    val showPrivacySheet by viewModel.showPrivacySheet.collectAsStateWithLifecycle()

    val context = LocalContext.current
    val focusManager = LocalFocusManager.current

    if (searchUiState !is SearchUiState.Idle) {
        BackHandler {
            focusManager.clearFocus()
            viewModel.returnToHome()
        }
    }

    val openUrl: (String) -> Unit = { url -> UrlOpener.openSafely(context, url) }

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        containerColor = MaterialTheme.colorScheme.background,
    ) { innerPadding ->
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .imePadding(),
        ) {
            val isWideScreen = maxWidth >= 840.dp

            if (searchUiState is SearchUiState.Idle) {
                HomeSearchLayout(
                    queryInput = queryInput,
                    selectedCategory = selectedCategory,
                    privacyPrefs = privacyPrefs,
                    onQueryChange = viewModel::onQueryInputChange,
                    onClearQuery = viewModel::clearQueryInput,
                    onSubmitSearch = {
                        focusManager.clearFocus()
                        viewModel.submitSearch()
                    },
                    onHistoryChipClick = { saved ->
                        focusManager.clearFocus()
                        viewModel.submitSearch(rawQuery = saved)
                    },
                    onCategorySelected = viewModel::onCategorySelected,
                    onOpenPrivacy = viewModel::openPrivacySheet,
                    onClearHistory = viewModel::clearHistory,
                )
            } else {
                ResultsLayout(
                    isWideScreen = isWideScreen,
                    queryInput = queryInput,
                    selectedCategory = selectedCategory,
                    searchUiState = searchUiState,
                    aiUiState = aiUiState,
                    followUpInput = followUpInput,
                    privacyPrefs = privacyPrefs,
                    onHomeClick = {
                        focusManager.clearFocus()
                        viewModel.returnToHome()
                    },
                    onQueryChange = viewModel::onQueryInputChange,
                    onClearQuery = viewModel::clearQueryInput,
                    onSubmitSearch = {
                        focusManager.clearFocus()
                        viewModel.submitSearch()
                    },
                    onCategorySelected = { category ->
                        focusManager.clearFocus()
                        viewModel.onCategorySelected(category)
                    },
                    onFollowUpInputChange = viewModel::onFollowUpInputChange,
                    onSubmitFollowUp = {
                        focusManager.clearFocus()
                        viewModel.submitFollowUp()
                    },
                    onOpenPrivacy = viewModel::openPrivacySheet,
                    onOpenUrl = openUrl,
                )
            }
        }
    }

    if (showPrivacySheet) {
        PrivacyBottomSheet(
            preferences = privacyPrefs,
            onSetHistoryConsent = viewModel::setHistoryConsent,
            onClearHistory = viewModel::clearHistory,
            onSetSafeSearchLevel = viewModel::setSafeSearchLevel,
            onDismiss = viewModel::closePrivacySheet,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HomeSearchLayout(
    queryInput: String,
    selectedCategory: SearchCategory,
    privacyPrefs: PrivacyPreferences,
    onQueryChange: (String) -> Unit,
    onClearQuery: () -> Unit,
    onSubmitSearch: () -> Unit,
    onHistoryChipClick: (String) -> Unit,
    onCategorySelected: (SearchCategory) -> Unit,
    onOpenPrivacy: () -> Unit,
    onClearHistory: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PrivacyStatusChip(
                historyEnabled = privacyPrefs.historyConsentGranted,
                onClick = onOpenPrivacy,
            )
        }

        Spacer(modifier = Modifier.height(56.dp))

        Column(
            modifier = Modifier.widthIn(max = 680.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            ProwsAiLogo(large = true)

            Text(
                text = "Live keyless web search via Firecrawl with grounded AI citations",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )

            SearchPillBar(
                query = queryInput,
                onQueryChange = onQueryChange,
                onClear = onClearQuery,
                onSubmit = onSubmitSearch,
            )

            CategoryTabsRow(
                selectedCategory = selectedCategory,
                onCategorySelected = onCategorySelected,
            )

            if (privacyPrefs.historyConsentGranted && privacyPrefs.searchHistory.isNotEmpty()) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.History,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                text = "Recent Searches",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        TextButton(onClick = onClearHistory) {
                            Text("Clear")
                        }
                    }

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        privacyPrefs.searchHistory.forEach { saved ->
                            Surface(
                                shape = RoundedCornerShape(20.dp),
                                color = MaterialTheme.colorScheme.surface,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .clip(RoundedCornerShape(20.dp))
                                    .clickable { onHistoryChipClick(saved) },
                            ) {
                                Text(
                                    text = saved,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                )
                            }
                        }
                    }
                }
            } else {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                    modifier = Modifier
                        .clip(RoundedCornerShape(20.dp))
                        .clickable(onClick = onOpenPrivacy),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Shield,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.tertiary,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = stringResource(R.string.privacy_default_banner),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(32.dp))
    }
}

@Composable
private fun ResultsLayout(
    isWideScreen: Boolean,
    queryInput: String,
    selectedCategory: SearchCategory,
    searchUiState: SearchUiState,
    aiUiState: AiUiState,
    followUpInput: String,
    privacyPrefs: PrivacyPreferences,
    onHomeClick: () -> Unit,
    onQueryChange: (String) -> Unit,
    onClearQuery: () -> Unit,
    onSubmitSearch: () -> Unit,
    onCategorySelected: (SearchCategory) -> Unit,
    onFollowUpInputChange: (String) -> Unit,
    onSubmitFollowUp: () -> Unit,
    onOpenPrivacy: () -> Unit,
    onOpenUrl: (String) -> Unit,
) {
    Column(modifier = Modifier.fillMaxSize()) {
        Surface(
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 1.dp,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier
                    .statusBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    ProwsAiLogo(
                        large = false,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable(onClick = onHomeClick)
                            .padding(horizontal = 4.dp, vertical = 6.dp)
                            .testTag("home_logo_button"),
                    )

                    if (isWideScreen) {
                        SearchPillBar(
                            query = queryInput,
                            onQueryChange = onQueryChange,
                            onClear = onClearQuery,
                            onSubmit = onSubmitSearch,
                            modifier = Modifier.weight(1f).widthIn(max = 680.dp),
                        )
                    } else {
                        Spacer(modifier = Modifier.weight(1f))
                    }

                    PrivacyStatusChip(
                        historyEnabled = privacyPrefs.historyConsentGranted,
                        onClick = onOpenPrivacy,
                    )
                }

                if (!isWideScreen) {
                    SearchPillBar(
                        query = queryInput,
                        onQueryChange = onQueryChange,
                        onClear = onClearQuery,
                        onSubmit = onSubmitSearch,
                    )
                }

                CategoryTabsRow(
                    selectedCategory = selectedCategory,
                    onCategorySelected = onCategorySelected,
                )
            }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outline)

        if (isWideScreen) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .navigationBarsPadding()
                    .padding(horizontal = 24.dp, vertical = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(24.dp),
            ) {
                Box(
                    modifier = Modifier
                        .weight(0.62f)
                        .fillMaxHeight(),
                ) {
                    SearchResultsFeed(
                        isWideScreen = true,
                        searchUiState = searchUiState,
                        aiUiState = aiUiState,
                        followUpInput = followUpInput,
                        showInlineAiCard = false,
                        onRetry = onSubmitSearch,
                        onFollowUpInputChange = onFollowUpInputChange,
                        onSubmitFollowUp = onSubmitFollowUp,
                        onOpenUrl = onOpenUrl,
                    )
                }

                Column(
                    modifier = Modifier
                        .weight(0.38f)
                        .widthIn(min = 320.dp, max = 460.dp)
                        .fillMaxHeight()
                        .verticalScroll(rememberScrollState()),
                ) {
                    AiAssistantCard(
                        aiState = aiUiState,
                        followUpInput = followUpInput,
                        onFollowUpInputChange = onFollowUpInputChange,
                        onSubmitFollowUp = onSubmitFollowUp,
                        onOpenUrl = onOpenUrl,
                    )
                }
            }
        } else {
            SearchResultsFeed(
                isWideScreen = false,
                searchUiState = searchUiState,
                aiUiState = aiUiState,
                followUpInput = followUpInput,
                showInlineAiCard = true,
                onRetry = onSubmitSearch,
                onFollowUpInputChange = onFollowUpInputChange,
                onSubmitFollowUp = onSubmitFollowUp,
                onOpenUrl = onOpenUrl,
                modifier = Modifier
                    .fillMaxSize()
                    .navigationBarsPadding(),
            )
        }
    }
}

@Composable
private fun SearchResultsFeed(
    isWideScreen: Boolean,
    searchUiState: SearchUiState,
    aiUiState: AiUiState,
    followUpInput: String,
    showInlineAiCard: Boolean,
    onRetry: () -> Unit,
    onFollowUpInputChange: (String) -> Unit,
    onSubmitFollowUp: () -> Unit,
    onOpenUrl: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    when (searchUiState) {
        SearchUiState.Idle -> Unit
        is SearchUiState.Loading -> {
            Box(
                modifier = modifier.fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    CircularProgressIndicator()
                    Text(
                        text = "Searching ${searchUiState.category.label} for \"${searchUiState.query}\"…",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        is SearchUiState.Error -> {
            Column(
                modifier = modifier
                    .fillMaxSize()
                    .padding(16.dp),
            ) {
                SearchErrorCard(
                    type = searchUiState.type,
                    message = searchUiState.message,
                    onRetry = onRetry,
                )
            }
        }

        is SearchUiState.Success -> {
            val bundle = searchUiState.bundle
            if (bundle.category == SearchCategory.IMAGES) {
                val columns = if (isWideScreen) 3 else 2
                LazyVerticalGrid(
                    columns = GridCells.Fixed(columns),
                    modifier = modifier
                        .fillMaxSize()
                        .testTag("results_feed"),
                    contentPadding = PaddingValues(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (showInlineAiCard) {
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            AiAssistantCard(
                                aiState = aiUiState,
                                followUpInput = followUpInput,
                                onFollowUpInputChange = onFollowUpInputChange,
                                onSubmitFollowUp = onSubmitFollowUp,
                                onOpenUrl = onOpenUrl,
                            )
                        }
                    }

                    item(span = { GridItemSpan(maxLineSpan) }) {
                        ResultCountHeader(bundle = bundle, count = bundle.imageResults.size)
                    }

                    if (bundle.imageResults.isEmpty()) {
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            EmptySearchResultsState(query = bundle.query)
                        }
                    } else {
                        items(bundle.imageResults, key = { "${it.pageUrl}_${it.imageUrl}" }) { item ->
                            ImageResultCard(result = item, onOpenUrl = onOpenUrl)
                        }
                    }
                }
            } else {
                LazyColumn(
                    modifier = modifier
                        .fillMaxSize()
                        .testTag("results_feed"),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (showInlineAiCard) {
                        item(key = "ai_overview") {
                            AiAssistantCard(
                                aiState = aiUiState,
                                followUpInput = followUpInput,
                                onFollowUpInputChange = onFollowUpInputChange,
                                onSubmitFollowUp = onSubmitFollowUp,
                                onOpenUrl = onOpenUrl,
                            )
                        }
                    }

                    when (bundle.category) {
                        SearchCategory.ALL -> {
                            item(key = "count_header") {
                                ResultCountHeader(bundle = bundle, count = bundle.webResults.size)
                            }
                            if (bundle.webResults.isEmpty()) {
                                item(key = "empty") { EmptySearchResultsState(query = bundle.query) }
                            } else {
                                items(bundle.webResults, key = { it.url }) { item ->
                                    WebResultCard(result = item, onOpenUrl = onOpenUrl)
                                }
                            }
                        }

                        SearchCategory.VIDEOS -> {
                            item(key = "count_header") {
                                ResultCountHeader(bundle = bundle, count = bundle.videoResults.size)
                            }
                            if (bundle.videoResults.isEmpty()) {
                                item(key = "empty") { EmptySearchResultsState(query = bundle.query) }
                            } else {
                                items(bundle.videoResults, key = { it.url }) { item ->
                                    VideoResultCard(result = item, onOpenUrl = onOpenUrl)
                                }
                            }
                        }

                        SearchCategory.NEWS -> {
                            item(key = "count_header") {
                                ResultCountHeader(bundle = bundle, count = bundle.newsResults.size)
                            }
                            if (bundle.newsResults.isEmpty()) {
                                item(key = "empty") { EmptySearchResultsState(query = bundle.query) }
                            } else {
                                items(bundle.newsResults, key = { it.url }) { item ->
                                    NewsResultCard(result = item, onOpenUrl = onOpenUrl)
                                }
                            }
                        }

                        SearchCategory.IMAGES -> Unit
                    }
                }
            }
        }
    }
}

@Composable
private fun ResultCountHeader(
    bundle: SearchBundle,
    count: Int,
) {
    Text(
        text = "$count live ${bundle.category.label.lowercase()} results (${bundle.elapsedMs} ms)",
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun EmptySearchResultsState(query: String) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(
            text = "No live results found for \"$query\" in this category. Try another query or category.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(16.dp),
        )
    }
}

@Composable
private fun PrivacyStatusChip(
    historyEnabled: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(20.dp))
            .clickable(onClick = onClick)
            .testTag("privacy_button"),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.Shield,
                contentDescription = null,
                tint = if (historyEnabled) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.tertiary
                },
                modifier = Modifier.size(16.dp),
            )
            Text(
                text = if (historyEnabled) {
                    stringResource(R.string.history_on_badge)
                } else {
                    stringResource(R.string.history_off_badge)
                },
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}
