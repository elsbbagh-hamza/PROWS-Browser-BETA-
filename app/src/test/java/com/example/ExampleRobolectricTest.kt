package com.example

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import com.example.data.repository.PlaceholderAiRepository
import com.example.data.repository.PrivacyPreferences
import com.example.data.repository.PrivacyPreferencesRepository
import com.example.data.repository.SearchOutcome
import com.example.data.repository.SearchRepository
import com.example.model.SafeSearchLevel
import com.example.model.SearchBundle
import com.example.model.SearchCategory
import com.example.model.WebSearchResult
import com.example.ui.ProwsAiScreen
import com.example.ui.theme.ProwsAiTheme
import com.example.viewmodel.SearchViewModel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun `read string from context`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val appName = context.getString(R.string.app_name)
        assertEquals("ProwsAI", appName)
    }

    @Test
    fun `prowsai home screen renders search bar categories and displays results with ai citations`() {
        val fakeRepo = object : SearchRepository {
            override suspend fun search(
                rawQuery: String,
                category: SearchCategory,
                safeSearch: SafeSearchLevel,
            ): SearchOutcome {
                return SearchOutcome.Success(
                    SearchBundle(
                        query = rawQuery,
                        category = category,
                        webResults = listOf(
                            WebSearchResult(
                                title = "Kotlin Programming Language",
                                url = "https://kotlinlang.org",
                                domain = "kotlinlang.org",
                                description = "A modern programming language that makes developers happier.",
                                faviconUrl = "https://kotlinlang.org/favicon.ico",
                            ),
                        ),
                        elapsedMs = 42L,
                    ),
                )
            }
        }

        val fakePrivacy = object : PrivacyPreferencesRepository {
            private val prefs = MutableStateFlow(PrivacyPreferences())
            override val preferences: Flow<PrivacyPreferences> = prefs
            override suspend fun setHistoryConsent(granted: Boolean) {
                prefs.value = prefs.value.copy(historyConsentGranted = granted)
            }
            override suspend fun setSafeSearchLevel(level: SafeSearchLevel) {
                prefs.value = prefs.value.copy(safeSearchLevel = level)
            }
            override suspend fun recordQueryIfConsented(sanitizedQuery: String) = Unit
            override suspend fun clearHistory() = Unit
        }

        val viewModel = SearchViewModel(
            searchRepository = fakeRepo,
            aiRepository = PlaceholderAiRepository(),
            privacyRepository = fakePrivacy,
        )

        composeTestRule.setContent {
            ProwsAiTheme {
                ProwsAiScreen(viewModel = viewModel)
            }
        }

        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("search_input").assertIsDisplayed()
        composeTestRule.onNodeWithTag("category_all").assertIsDisplayed()
        composeTestRule.onNodeWithTag("category_images").assertIsDisplayed()
        composeTestRule.onNodeWithTag("category_videos").assertIsDisplayed()
        composeTestRule.onNodeWithTag("category_news").assertIsDisplayed()
        composeTestRule.onNodeWithTag("privacy_button").assertIsDisplayed()

        composeTestRule.onNodeWithTag("search_input").performTextInput("kotlin")
        composeTestRule.onNodeWithTag("search_submit_button").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("ai_assistant_card").assertIsDisplayed()
        composeTestRule.onNodeWithTag("citation_chip_1").assertExists()
        composeTestRule.onNodeWithTag("results_feed")
            .performScrollToNode(androidx.compose.ui.test.hasText("Kotlin Programming Language"))
        composeTestRule.onNodeWithText("Kotlin Programming Language").assertIsDisplayed()
    }

    @Test
    fun `main activity launches and renders home screen without crashing`() {
        val controller = org.robolectric.Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        org.junit.Assert.assertNotNull(activity)
        org.junit.Assert.assertFalse(activity.isFinishing)
        org.junit.Assert.assertNotNull(activity.window.decorView.findViewById(android.R.id.content))
    }
}
