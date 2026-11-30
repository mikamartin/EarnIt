package com.earnit.app

import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.filterToOne
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.earnit.app.data.AppColorScheme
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

@UiTest
@Settings
@HiltAndroidTest
@RunWith(AndroidJUnit4::class)
class SettingsUiTest {
    @get:Rule(order = 0)
    val hiltRule = HiltAndroidRule(this)

    @get:Rule(order = 1)
    val composeTestRule = createAndroidComposeRule<MainActivity>()

    @Inject lateinit var settingsRepository: SettingsRepository

    @Before
    fun setUp() {
        hiltRule.inject()
        resetAppState()
        runBlocking {
            settingsRepository.updateColorScheme(AppColorScheme.WARM_GOLD)
            settingsRepository.updateNotesMandatory(false)
            settingsRepository.disableDevMode()
        }
    }

    @Test
    fun colorScheme_selectionPersistsAfterRecreate() {
        composeTestRule.onNodeWithContentDescription(Strings.NAV_SETTINGS_DESC).performClick()
        composeTestRule.onNodeWithText(Strings.THEME_OCEAN_BLUE).performScrollTo().performClick()

        composeTestRule.activityRule.scenario.recreate()

        composeTestRule.onNodeWithContentDescription(Strings.NAV_SETTINGS_DESC).performClick()
        composeTestRule.onNodeWithText(Strings.THEME_OCEAN_BLUE).assertIsSelected()

        val saved = runBlocking { settingsRepository.settings.first() }
        assertEquals(AppColorScheme.OCEAN_BLUE, saved.colorScheme)
    }

    @Test
    fun notesMandatory_logButtonDisabledUntilNoteEntered() {
        // Create task
        composeTestRule.createTask("Push-ups")

        // Create reward
        composeTestRule.createReward("Movie Night", cost = "5")

        // Link task to reward via Reward Detail
        composeTestRule.onNodeWithContentDescription(Strings.NAV_PRIZES_DESC).performClick()
        composeTestRule.onNodeWithText("Movie Night").performClick()
        composeTestRule.onNodeWithText(Strings.REWARD_ADD_TASK_BTN).performClick()
        composeTestRule.onNodeWithText("Push-ups").performClick()
        composeTestRule.onNodeWithText(Strings.ADD_TASK_CONFIRM_BTN).performClick()

        // Enable Notes required in Settings
        composeTestRule.onNodeWithContentDescription(Strings.NAV_SETTINGS_DESC).performClick()
        composeTestRule.onNodeWithText(Strings.SETTINGS_NOTES_TOGGLE).performScrollTo()
        composeTestRule.onNodeWithContentDescription(Strings.SETTINGS_NOTES_DESC).performClick()

        // Back to reward detail and open log dialog
        composeTestRule.onNodeWithContentDescription(Strings.NAV_PRIZES_DESC).performClick()
        composeTestRule.onNodeWithText("Movie Night").performClick()
        composeTestRule.onNodeWithText(Strings.LOG_BTN).performClick()
        // Two nodes match "Push-ups" (dialog row + linked task in background); filter to the clickable row.
        composeTestRule.onAllNodesWithText("Push-ups").filterToOne(hasClickAction()).performClick()

        // LOG must be disabled with no note entered
        composeTestRule.onNodeWithText(Strings.DIALOG_LOG_BTN).assertIsNotEnabled()

        // Entering a note should enable it
        composeTestRule.onNodeWithText(Strings.LOG_NOTE_MANDATORY_LABEL).performTextInput("Done 10 reps")
        composeTestRule.onNodeWithText(Strings.DIALOG_LOG_BTN).assertIsEnabled()
    }
}
