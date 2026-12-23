package com.example

import android.content.Intent
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AppLanguage
import com.example.data.local.AppThemeMode
import com.example.data.local.UserPreferences
import com.example.ui.screens.AboutVidoxScreen
import com.example.ui.screens.PrivacyPolicyScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.VIDOX_DEVELOPER_NAME
import com.example.ui.screens.VIDOX_PRIVACY_LAST_UPDATED_AR
import com.example.ui.screens.VIDOX_SUPPORT_EMAIL
import com.example.ui.screens.buildSupportEmailIntent
import com.example.ui.screens.resolveInstalledVersionName
import com.example.ui.theme.SafiTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AboutAndPrivacyRobolectricTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun settingsScreen_displaysAboutVidoxEntryAndTriggersNavigation() {
        var openedAbout = false
        composeRule.setContent {
            SafiTheme(themeMode = AppThemeMode.DARK, language = AppLanguage.ARABIC) {
                SettingsScreen(
                    preferences = UserPreferences(),
                    records = emptyList(),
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
                    onOpenAboutVidox = { openedAbout = true }
                )
            }
        }

        composeRule.onNodeWithTag("settings_lazy_column")
            .performScrollToNode(hasTestTag("settings_section_about"))
        composeRule.onNodeWithTag("settings_about_vidox_button").assertIsDisplayed().performClick()
        assertTrue("Tapping About VIDOX card must open About screen", openedAbout)
    }

    @Test
    fun aboutVidoxScreen_displaysDynamicVersionFeaturesDeveloperEmailAndPrivacyAction() {
        val context = ApplicationProvider.getApplicationContext<SafiApplication>()
        val expectedVersion = resolveInstalledVersionName(context)
        assertTrue("Installed versionName must not be blank", expectedVersion.isNotBlank())

        var backPressed = false
        var privacyOpened = false

        composeRule.setContent {
            SafiTheme(themeMode = AppThemeMode.DARK, language = AppLanguage.ARABIC) {
                AboutVidoxScreen(
                    onBack = { backPressed = true },
                    onOpenPrivacyPolicy = { privacyOpened = true }
                )
            }
        }

        composeRule.onNodeWithTag("about_version_badge").assertTextContains(expectedVersion, substring = true)

        composeRule.onNodeWithTag("about_vidox_list")
            .performScrollToNode(hasTestTag("about_app_version_value"))
        composeRule.onNodeWithTag("about_app_name_value").assertTextContains("VIDOX")
        composeRule.onNodeWithTag("about_app_version_value").assertTextContains(expectedVersion)
        composeRule.onNodeWithTag("about_developer_value").assertTextContains(VIDOX_DEVELOPER_NAME)

        composeRule.onNodeWithTag("about_vidox_list")
            .performScrollToNode(hasTestTag("about_privacy_policy_row"))
        composeRule.onNodeWithTag("about_privacy_policy_row").assertIsDisplayed().performClick()
        assertTrue(privacyOpened)

        composeRule.onNodeWithTag("about_vidox_list")
            .performScrollToNode(hasTestTag("about_contact_email_row"))
        composeRule.onNodeWithTag("about_contact_email_row").assertIsDisplayed()
        composeRule.onNodeWithText(VIDOX_SUPPORT_EMAIL, useUnmergedTree = true).assertIsDisplayed()

        composeRule.onNodeWithTag("about_vidox_list")
            .performScrollToNode(hasTestTag("about_copyright_footer"))
        composeRule.onNodeWithTag("about_copyright_footer")
            .assertTextContains("جميع الحقوق محفوظة © 2026 MTSOFT")

        composeRule.onNodeWithTag("about_back_button").performClick()
        assertTrue(backPressed)
    }

    @Test
    fun privacyPolicyScreen_displaysAllTenClausesAdMobEmailAndClosingBanner() {
        var backPressed = false
        composeRule.setContent {
            SafiTheme(themeMode = AppThemeMode.DARK, language = AppLanguage.ARABIC) {
                PrivacyPolicyScreen(onBack = { backPressed = true })
            }
        }

        composeRule.onNodeWithTag("privacy_last_updated").assertTextContains(VIDOX_PRIVACY_LAST_UPDATED_AR)

        for (i in 1..10) {
            composeRule.onNodeWithTag("privacy_policy_list")
                .performScrollToNode(hasTestTag("privacy_section_$i"))
            composeRule.onNodeWithTag("privacy_section_$i").assertIsDisplayed()
        }

        composeRule.onNodeWithTag("privacy_policy_list")
            .performScrollToNode(hasTestTag("privacy_section_4"))
        composeRule.onNodeWithText("Google AdMob", substring = true).assertIsDisplayed()

        composeRule.onNodeWithTag("privacy_policy_list")
            .performScrollToNode(hasTestTag("privacy_contact_email_button"))
        composeRule.onNodeWithTag("privacy_contact_email_button").assertIsDisplayed()
        composeRule.onNodeWithText(VIDOX_SUPPORT_EMAIL, useUnmergedTree = true).assertIsDisplayed()

        composeRule.onNodeWithTag("privacy_policy_list")
            .performScrollToNode(hasTestTag("privacy_closing_line"))
        composeRule.onNodeWithTag("privacy_closing_line").assertTextContains("VIDOX – خصوصيتك تهمنا.")

        composeRule.onNodeWithTag("privacy_back_button").performClick()
        assertTrue(backPressed)
    }

    @Test
    fun buildSupportEmailIntent_targetsMailtoSupportAddress() {
        val intent = buildSupportEmailIntent(VIDOX_SUPPORT_EMAIL, "VIDOX Support")
        assertEquals(Intent.ACTION_SENDTO, intent.action)
        assertEquals("mailto:$VIDOX_SUPPORT_EMAIL", intent.dataString)
        assertEquals(VIDOX_SUPPORT_EMAIL, intent.getStringArrayExtra(Intent.EXTRA_EMAIL)?.firstOrNull())
    }
}
