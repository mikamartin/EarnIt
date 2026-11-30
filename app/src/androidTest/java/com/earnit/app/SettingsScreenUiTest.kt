package com.earnit.app

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextReplacement
import androidx.test.espresso.Espresso
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.earnit.app.data.MascotId
import com.earnit.app.data.SettingsRepository
import com.earnit.app.tags.Settings
import com.earnit.app.tags.UiTest
import com.earnit.app.ui.Strings
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import javax.inject.Inject

/**
 * Covers EARNIT_SPEC.md §6 App Settings behaviours that had no automated coverage before the
 * SettingsScreen split: nickname/greeting, random nickname override, show-quote toggle, the
 * default unlocked-mascot set, mascot selection persistence, max reward count's default value
 * and enforcement through the Settings slider itself (not just the repository), and the
 * About/Data/Clean Up nav rows. Colour scheme persistence and Notes Required are already
 * covered by SettingsUiTest.
 */
@UiTest
@Settings
@HiltAndroidTest
@RunWith(AndroidJUnit4::class)
class SettingsScreenUiTest {
    @get:Rule(order = 0)
    val hiltRule = HiltAndroidRule(this)

    @get:Rule(order = 1)
    val composeTestRule = createAndroidComposeRule<MainActivity>()

    @Inject lateinit var settingsRepository: SettingsRepository

    @Before
    fun setUp() {
        hiltRule.inject()
        resetAppState()
        runBlocking { settingsRepository.updateNotesMandatory(false) }
    }

    @Test
    fun nickname_editedInSettings_displaysInHomeGreeting() {
        composeTestRule.onNodeWithContentDescription(Strings.NAV_SETTINGS_DESC).performClick()
        composeTestRule.onNodeWithText("Babe").performScrollTo().performTextReplacement("Zorro")
        composeTestRule.onNodeWithText("Zorro").performImeAction()

        composeTestRule.onNodeWithContentDescription(Strings.NAV_PRIZES_DESC).performClick()
        composeTestRule.onNodeWithText("Earn It, Zorro!").assertIsDisplayed()
    }

    @Test
    fun nickname_clearedField_greetingShowsNoAddress() {
        composeTestRule.onNodeWithContentDescription(Strings.NAV_SETTINGS_DESC).performClick()
        composeTestRule.onNodeWithText("Babe").performScrollTo().performTextClearance()
        composeTestRule.onNodeWithText(Strings.SETTINGS_NAME_PLACEHOLDER).performImeAction()

        composeTestRule.onNodeWithContentDescription(Strings.NAV_PRIZES_DESC).performClick()
        composeTestRule.onNodeWithText("Earn It!").assertIsDisplayed()
    }

    @Test
    fun useRandomNickname_enabled_overridesTypedNicknameOnHomeGreeting() {
        composeTestRule.onNodeWithContentDescription(Strings.NAV_SETTINGS_DESC).performClick()
        composeTestRule.onNodeWithText("Babe").performScrollTo().performTextReplacement("Zorro")
        composeTestRule.onNodeWithText("Zorro").performImeAction()

        composeTestRule.onNodeWithContentDescription(Strings.NAV_PRIZES_DESC).performClick()
        composeTestRule.onNodeWithText("Earn It, Zorro!").assertIsDisplayed()

        composeTestRule.onNodeWithContentDescription(Strings.NAV_SETTINGS_DESC).performClick()
        composeTestRule.onNodeWithContentDescription("Random name").performScrollTo().performClick()

        composeTestRule.onNodeWithContentDescription(Strings.NAV_PRIZES_DESC).performClick()
        composeTestRule.onNodeWithText("Earn It, Zorro!").assertDoesNotExist()
        composeTestRule.waitUntil(timeoutMillis = 5_000) {
            composeTestRule
                .onAllNodes(
                    SemanticsMatcher("greeting shows a random, non-Zorro nickname") { node ->
                        node.config.getOrNull(SemanticsProperties.Text)?.any {
                            it.text.startsWith("Earn It, ") && it.text != "Earn It, Zorro!"
                        } == true
                    },
                ).fetchSemanticsNodes()
                .isNotEmpty()
        }
    }

    @Test
    fun showQuote_toggleOff_hidesQuoteSection_toggleOn_showsItAgain() {
        composeTestRule.onNodeWithContentDescription(Strings.NAV_SETTINGS_DESC).performClick()
        composeTestRule.onNodeWithContentDescription(Strings.SETTINGS_QUOTE_TOGGLE).performScrollTo().performClick()

        composeTestRule.onNodeWithContentDescription(Strings.NAV_PRIZES_DESC).performClick()
        assertEquals(
            0,
            composeTestRule.onAllNodesWithText(Strings.HOME_QUOTE_SECTION).fetchSemanticsNodes().size,
        )

        composeTestRule.onNodeWithContentDescription(Strings.NAV_SETTINGS_DESC).performClick()
        composeTestRule.onNodeWithContentDescription(Strings.SETTINGS_QUOTE_TOGGLE).performScrollTo().performClick()

        composeTestRule.onNodeWithContentDescription(Strings.NAV_PRIZES_DESC).performClick()
        composeTestRule.onNodeWithText(Strings.HOME_QUOTE_SECTION).assertIsDisplayed()
    }

    @Test
    fun maxRewardCount_freshInstall_defaultsToFive() {
        composeTestRule.onNodeWithContentDescription(Strings.NAV_SETTINGS_DESC).performClick()
        composeTestRule
            .onNodeWithText("${Strings.SETTINGS_MAX_LABEL}: 5")
            .performScrollTo()
            .assertIsDisplayed()
    }

    @Test
    fun maxRewardCount_editedInSettingsSlider_enforcesCapOnHomeFab() {
        composeTestRule.onNodeWithContentDescription(Strings.NAV_SETTINGS_DESC).performClick()
        composeTestRule
            .onNodeWithContentDescription("${Strings.SETTINGS_MAX_LABEL} 1")
            .performScrollTo()
            .performClick()
        composeTestRule.waitUntil(timeoutMillis = 5_000) {
            composeTestRule
                .onAllNodesWithText("${Strings.SETTINGS_MAX_LABEL}: 1")
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        composeTestRule
            .onNodeWithText("${Strings.SETTINGS_MAX_LABEL}: 1")
            .assertIsDisplayed()

        composeTestRule.createReward("Solo Reward", cost = "5")

        composeTestRule.onNodeWithContentDescription(Strings.NAV_PRIZES_DESC).performClick()
        composeTestRule.onNodeWithContentDescription("New Reward").performClick()

        composeTestRule.waitUntil(timeoutMillis = 5_000) {
            composeTestRule
                .onAllNodesWithText(Strings.MAX_REWARD_TOOLTIP)
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        composeTestRule.onNodeWithText(Strings.MAX_REWARD_TOOLTIP).assertIsDisplayed()
    }

    @Test
    fun mascotPicker_defaultUnlockedSet_onlyPugslyAndTabbySelectable() {
        composeTestRule.onNodeWithContentDescription(Strings.NAV_SETTINGS_DESC).performClick()
        composeTestRule.onNodeWithText(Strings.MASCOT_SECTION_TITLE).performScrollTo().performClick()

        // The row behind the dialog also shows the current mascot's name ("Pugsly"), so scope
        // lookups to the dialog's own window via isDialog(), mirroring CancelDismissAssertions.
        composeTestRule.onNode(hasAnyAncestor(isDialog()) and hasText("Pugsly")).assertHasClickAction()
        composeTestRule.onNode(hasAnyAncestor(isDialog()) and hasText("Tabby")).assertHasClickAction()
        // Panda is the first locked mascot, so its unlock hint is shown but its name is hidden;
        // further-locked mascots (e.g. Penguin) show neither a name nor a hint per the
        // "only the next slot" reveal rule.
        composeTestRule.onNodeWithText("Claim your 1st reward").assertIsDisplayed()
        composeTestRule.onNode(hasAnyAncestor(isDialog()) and hasText("Panda")).assertDoesNotExist()
        assertEquals(
            0,
            composeTestRule.onAllNodesWithText("Penguin").fetchSemanticsNodes().size,
        )
    }

    @Test
    fun selectedMascot_choiceOfUnlockedMascot_persistsAfterRecreate() {
        composeTestRule.onNodeWithContentDescription(Strings.NAV_SETTINGS_DESC).performClick()
        composeTestRule.onNodeWithText(Strings.MASCOT_SECTION_TITLE).performScrollTo().performClick()
        composeTestRule.onNodeWithText(Strings.MASCOT_PICKER_TITLE).assertIsDisplayed()
        composeTestRule.onNodeWithText("Tabby").performClick()
        composeTestRule.onNodeWithText(Strings.MASCOT_PICKER_TITLE).assertDoesNotExist()

        composeTestRule.activityRule.scenario.recreate()

        composeTestRule.onNodeWithContentDescription(Strings.NAV_SETTINGS_DESC).performClick()
        composeTestRule.onNodeWithText("Tabby").assertIsDisplayed()

        val saved = runBlocking { settingsRepository.settings.first() }
        assertEquals(MascotId.TABBY, saved.selectedMascotId)
    }

    @Test
    fun mascotPicker_backPressDismiss_doesNotChangeSelection() {
        composeTestRule.onNodeWithContentDescription(Strings.NAV_SETTINGS_DESC).performClick()
        composeTestRule.onNodeWithText(Strings.MASCOT_SECTION_TITLE).performScrollTo().performClick()
        composeTestRule.onNodeWithText(Strings.MASCOT_PICKER_TITLE).assertIsDisplayed()

        // No explicit Cancel/Close button exists on this dialog — its only dismiss path is
        // backdrop tap or the system back gesture.
        Espresso.pressBack()

        composeTestRule.onNodeWithText(Strings.MASCOT_PICKER_TITLE).assertDoesNotExist()
        val saved = runBlocking { settingsRepository.settings.first() }
        assertEquals(MascotId.PUGSLY, saved.selectedMascotId)
    }

    @Test
    fun aboutRow_navigatesToAboutScreen() {
        composeTestRule.onNodeWithContentDescription(Strings.NAV_SETTINGS_DESC).performClick()
        composeTestRule.onNodeWithText(Strings.APP_NAME).performClick()

        composeTestRule.onNodeWithText(Strings.ABOUT_RATE_LABEL).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun aboutScreen_doesNotClaimDataNeverLeavesThePhone() {
        composeTestRule.onNodeWithContentDescription(Strings.NAV_SETTINGS_DESC).performClick()
        composeTestRule.onNodeWithText(Strings.APP_NAME).performClick()

        // Regression guard for the backup/privacy copy fix: Auto Backup can upload to the
        // user's Google account, so the About screen must not claim data never leaves the phone.
        assertEquals(
            0,
            composeTestRule.onAllNodesWithText("stays right here", substring = true).fetchSemanticsNodes().size,
        )
        composeTestRule.onNodeWithText("Google account", substring = true).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun aboutScreen_displaysDisclaimer() {
        composeTestRule.onNodeWithContentDescription(Strings.NAV_SETTINGS_DESC).performClick()
        composeTestRule.onNodeWithText(Strings.APP_NAME).performClick()

        composeTestRule.onNodeWithText(Strings.ABOUT_DISCLAIMER_TITLE).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun dataRow_navigatesToDataScreen() {
        composeTestRule.onNodeWithContentDescription(Strings.NAV_SETTINGS_DESC).performClick()
        composeTestRule.onNodeWithText(Strings.SETTINGS_DATA_TITLE).performScrollTo().performClick()

        composeTestRule.onNodeWithText(Strings.SETTINGS_DATA_TITLE).assertIsDisplayed()
        composeTestRule.onNodeWithText(Strings.DATA_EXPORT_TITLE).assertIsDisplayed()
    }

    @Test
    fun cloudBackupToggle_defaultsOn_turnedOff_persistsAfterRecreate() {
        composeTestRule.onNodeWithContentDescription(Strings.NAV_SETTINGS_DESC).performClick()
        composeTestRule.onNodeWithText(Strings.SETTINGS_DATA_TITLE).performScrollTo().performClick()

        val initial = runBlocking { settingsRepository.settings.first() }
        assertEquals(true, initial.cloudBackupEnabled)

        composeTestRule.onNodeWithContentDescription(Strings.DATA_CLOUD_BACKUP_TITLE).performScrollTo().performClick()

        composeTestRule.activityRule.scenario.recreate()

        composeTestRule.onNodeWithContentDescription(Strings.NAV_SETTINGS_DESC).performClick()
        composeTestRule.onNodeWithText(Strings.SETTINGS_DATA_TITLE).performScrollTo().performClick()
        composeTestRule.onNodeWithContentDescription(Strings.DATA_CLOUD_BACKUP_TITLE).assertIsOff()

        val saved = runBlocking { settingsRepository.settings.first() }
        assertEquals(false, saved.cloudBackupEnabled)
    }

    @Test
    fun cleanUpRow_navigatesToCleanUpScreen() {
        composeTestRule.onNodeWithContentDescription(Strings.NAV_SETTINGS_DESC).performClick()
        composeTestRule.onNodeWithText(Strings.SETTINGS_CLEANUP_ROW).performScrollTo().performClick()

        composeTestRule.onNodeWithText(Strings.CLEANUP_SCREEN_TITLE).assertIsDisplayed()
    }
}
