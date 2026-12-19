package com.example

import android.app.Application
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AppLanguage
import com.example.data.local.AppThemeMode
import com.example.data.local.LinkHistoryEntity
import com.example.data.local.SafiDatabase
import com.example.data.local.UrlSanitizer
import com.example.data.local.UserPreferences
import com.example.domain.model.SocialPlatform
import com.example.ui.screens.SettingsScreen
import com.example.ui.theme.SafiTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class SettingsHistoryRobolectricTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun urlSanitizer_stripsCredentialsTokensAndSecrets_whilePreservingVideoParams() {
        val raw = "https://alice:SuperSecretPass@www.youtube.com/watch?v=dQw4w9WgXcQ&access_token=tok123&password=pw&t=42&api_key=k99#id_token=jwt123"
        val sanitized = UrlSanitizer.sanitizeForHistory(raw)

        assertFalse(sanitized.contains("alice"))
        assertFalse(sanitized.contains("SuperSecretPass"))
        assertFalse(sanitized.contains("access_token"))
        assertFalse(sanitized.contains("tok123"))
        assertFalse(sanitized.contains("password="))
        assertFalse(sanitized.contains("api_key"))
        assertFalse(sanitized.contains("id_token"))
        assertTrue(sanitized.contains("v=dQw4w9WgXcQ"))
        assertTrue(sanitized.contains("t=42"))
        assertEquals("https://www.youtube.com/watch?v=dQw4w9WgXcQ&t=42", sanitized)
    }

    @Test
    fun settingsScreen_english_hasSingleUnifiedHistorySection_withoutSeparateLinkHistoryOrRecentLinks() {
        composeTestRule.setContent {
            SafiTheme(themeMode = AppThemeMode.LIGHT, language = AppLanguage.ENGLISH) {
                SettingsScreen(
                    preferences = UserPreferences(language = AppLanguage.ENGLISH, themeMode = AppThemeMode.LIGHT),
                    records = emptyList(),
                    linkHistory = emptyList(),
                    onLanguageChange = {},
                    onThemeModeChange = {},
                    onPreferredQualityChange = {},
                    onMaxSizeMbChange = {},
                    onSaveSubfolderChange = {},
                    onMaxConcurrentChange = {},
                    onWifiOnlyChange = {},
                    onBiometricChange = {},
                    onConfigureVaultPin = {},
                    onOpenStorageManager = {},
                    onClearHistory = {}
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("settings_header_history").performScrollTo().assertIsDisplayed()
        composeTestRule.onAllNodesWithText("History").assertCountEquals(1)
        composeTestRule.onAllNodesWithText("Link History").assertCountEquals(0)
        composeTestRule.onAllNodesWithText("Recent Links").assertCountEquals(0)

        composeTestRule.onNodeWithTag("settings_header_history").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("settings_history_empty_state").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun settingsScreen_arabic_hasSingleUnifiedHistorySection() {
        composeTestRule.setContent {
            SafiTheme(themeMode = AppThemeMode.LIGHT, language = AppLanguage.ARABIC) {
                SettingsScreen(
                    preferences = UserPreferences(language = AppLanguage.ARABIC, themeMode = AppThemeMode.LIGHT),
                    records = emptyList(),
                    linkHistory = emptyList(),
                    onLanguageChange = {},
                    onThemeModeChange = {},
                    onPreferredQualityChange = {},
                    onMaxSizeMbChange = {},
                    onSaveSubfolderChange = {},
                    onMaxConcurrentChange = {},
                    onWifiOnlyChange = {},
                    onBiometricChange = {},
                    onConfigureVaultPin = {},
                    onOpenStorageManager = {},
                    onClearHistory = {}
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("settings_header_history").performScrollTo().assertIsDisplayed()
        composeTestRule.onAllNodesWithText("السجل").assertCountEquals(1)
        composeTestRule.onAllNodesWithText("سجل الروابط").assertCountEquals(0)
        composeTestRule.onAllNodesWithText("الروابط الحديثة").assertCountEquals(0)
    }

    @Test
    fun settingsScreen_historySection_ordersNewestFirst_reExtracts_copies_deletes_andClearsWithConfirmation() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("init", ""))

        var reExtractedUrl: String? = null
        var deletedId: Long? = null
        var clearAllConfirmed = false

        val older = LinkHistoryEntity(
            id = 1L,
            url = "https://www.instagram.com/reel/older111",
            platformName = SocialPlatform.INSTAGRAM.name,
            title = "Older Reel",
            succeeded = true,
            createdAt = 1_000L
        )
        val newer = LinkHistoryEntity(
            id = 2L,
            url = "https://user:pass@www.youtube.com/watch?v=newer222&token=secret99",
            platformName = SocialPlatform.YOUTUBE.name,
            title = "Newer Video",
            succeeded = true,
            createdAt = 2_000L
        )

        composeTestRule.setContent {
            SafiTheme(themeMode = AppThemeMode.LIGHT, language = AppLanguage.ENGLISH) {
                Box(modifier = Modifier.width(412.dp).height(915.dp)) {
                    SettingsScreen(
                        preferences = UserPreferences(language = AppLanguage.ENGLISH, themeMode = AppThemeMode.LIGHT),
                        records = emptyList(),
                        linkHistory = listOf(older, newer),
                        onLanguageChange = {},
                        onThemeModeChange = {},
                        onPreferredQualityChange = {},
                        onMaxSizeMbChange = {},
                        onSaveSubfolderChange = {},
                        onMaxConcurrentChange = {},
                        onWifiOnlyChange = {},
                        onBiometricChange = {},
                        onConfigureVaultPin = {},
                        onOpenStorageManager = {},
                        onClearHistory = {},
                        onReExtractLink = { reExtractedUrl = it },
                        onDeleteLinkHistoryItem = { deletedId = it },
                        onClearLinkHistory = { clearAllConfirmed = true }
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        // Expand unified History section
        composeTestRule.onNodeWithTag("settings_header_history").performScrollTo().performClick()
        composeTestRule.waitForIdle()

        // Scroll so both items are visible simultaneously, then verify newest appears above older
        composeTestRule.onNodeWithTag("settings_history_item_1").performScrollTo()
        composeTestRule.waitForIdle()
        val newerBounds = composeTestRule.onNodeWithTag("settings_history_item_2").getUnclippedBoundsInRoot()
        val olderBounds = composeTestRule.onNodeWithTag("settings_history_item_1").getUnclippedBoundsInRoot()
        assertTrue(
            "Expected newer link (${newerBounds.top}) above older link (${olderBounds.top})",
            newerBounds.top < olderBounds.top
        )

        // Sensitive credentials/tokens are stripped from displayed URL
        composeTestRule.onNodeWithText("https://www.youtube.com/watch?v=newer222", useUnmergedTree = true).assertIsDisplayed()

        // Tapping a link re-processes the sanitized URL
        composeTestRule.onNodeWithTag("settings_history_open_2").performScrollTo().performClick()
        assertEquals("https://www.youtube.com/watch?v=newer222", reExtractedUrl)

        // Copy button copies sanitized URL to clipboard
        composeTestRule.onNodeWithTag("settings_history_copy_2").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        val copiedText = clipboard.primaryClip?.getItemAt(0)?.text?.toString()
        assertEquals("https://www.youtube.com/watch?v=newer222", copiedText)
        composeTestRule.onNodeWithText("Copied", useUnmergedTree = true).assertIsDisplayed()

        // Delete single entry
        composeTestRule.onNodeWithTag("settings_history_delete_1").performScrollTo().performClick()
        assertEquals(1L, deletedId)

        // Clear all shows confirmation dialog before clearing
        composeTestRule.onNodeWithTag("settings_history_clear_all_button").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        assertFalse(clearAllConfirmed)
        composeTestRule.onNodeWithTag("confirm_clear_link_history_button").performClick()
        assertTrue(clearAllConfirmed)
    }

    @Test
    fun roomLinkHistoryDao_persistsNewestFirst_deletesAndClears() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, SafiDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val dao = db.linkHistoryDao()
            val id1 = dao.insert(
                LinkHistoryEntity(
                    url = UrlSanitizer.sanitizeForHistory("https://www.tiktok.com/@a/video/1?access_token=abc"),
                    platformName = SocialPlatform.TIKTOK.name,
                    title = "First",
                    succeeded = true,
                    createdAt = 100L
                )
            )
            val id2 = dao.insert(
                LinkHistoryEntity(
                    url = UrlSanitizer.sanitizeForHistory("https://www.youtube.com/watch?v=2&password=xyz"),
                    platformName = SocialPlatform.YOUTUBE.name,
                    title = "Second",
                    succeeded = true,
                    createdAt = 200L
                )
            )

            val all = dao.observeAll().first()
            assertEquals(listOf(id2, id1), all.map { it.id })
            assertEquals("https://www.youtube.com/watch?v=2", all[0].url)
            assertEquals("https://www.tiktok.com/@a/video/1", all[1].url)

            dao.deleteById(id1)
            assertEquals(listOf(id2), dao.observeAll().first().map { it.id })

            dao.clearAll()
            assertTrue(dao.observeAll().first().isEmpty())
        } finally {
            db.close()
        }
    }
}
