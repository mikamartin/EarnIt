package com.earnit.app.viewmodel

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.glance.appwidget.updateAll
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.earnit.app.data.AppColorScheme
import com.earnit.app.data.AppSettings
import com.earnit.app.data.CopyRewardOutcome
import com.earnit.app.data.EarnItRepository
import com.earnit.app.data.EarnItUiState
import com.earnit.app.data.ImportFileTooLargeException
import com.earnit.app.data.ImportInvalidJsonException
import com.earnit.app.data.ImportUnreadableException
import com.earnit.app.data.ImportWrongFileTypeException
import com.earnit.app.data.ImportWrongSchemaException
import com.earnit.app.data.MascotId
import com.earnit.app.data.Mascots
import com.earnit.app.data.RewardEntity
import com.earnit.app.data.SettingsRepository
import com.earnit.app.data.TaskEntity
import com.earnit.app.data.TaskTemplate
import com.earnit.app.ui.Strings
import com.earnit.app.ui.onboarding.OnboardingStep
import com.earnit.app.ui.randomNicknames
import com.earnit.app.widget.EarnItGlanceWidget
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit
import javax.inject.Inject

@HiltViewModel
class EarnItViewModel
    @Inject
    constructor(
        private val repository: EarnItRepository,
        private val settingsRepository: SettingsRepository,
        @param:ApplicationContext private val context: Context,
    ) : ViewModel() {
        var sessionNickname by mutableStateOf(randomNicknames.random())
            private set

        // Held here, not as screen-local state, because the flow spans two screens (the welcome
        // beat on Home, the rest on Create Reward) and navigating between them disposes and
        // recreates each screen's composition.
        var onboardingStep by mutableStateOf<OnboardingStep>(OnboardingStep.Intro)
            private set

        fun updateOnboardingStep(step: OnboardingStep) {
            onboardingStep = step
        }

        val settings: StateFlow<AppSettings> =
            settingsRepository.settings
                .catch { emit(AppSettings()) }
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), AppSettings())

        // settings above starts at the AppSettings() seed until the real DataStore value loads.
        // On a genuine fresh install the real value IS AppSettings() (all defaults), so the
        // StateFlow only ever emits once — a drop(1)-style "skip the seed" check would silently
        // swallow that one real emission and never fire. This flips only once the underlying
        // repository flow (uncollapsed by stateIn's equality check) has actually produced a
        // value, regardless of what that value is.
        private val _settingsLoaded = MutableStateFlow(false)
        val settingsLoaded: StateFlow<Boolean> = _settingsLoaded.asStateFlow()

        init {
            viewModelScope.launch {
                settingsRepository.settings.first()
                _settingsLoaded.value = true
            }
        }

        val uiState: StateFlow<EarnItUiState> =
            repository
                .observeUiState()
                .catch { emit(EarnItUiState()) }
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), EarnItUiState())

        private val _pendingTaskId = MutableStateFlow<Long?>(null)
        val pendingTaskId: StateFlow<Long?> = _pendingTaskId.asStateFlow()

        private val _pendingRewardId = MutableStateFlow<Long?>(null)
        val pendingRewardId: StateFlow<Long?> = _pendingRewardId.asStateFlow()

        private val _newlyUnlockedMascot = MutableSharedFlow<MascotId>(extraBufferCapacity = 1)
        val newlyUnlockedMascot: SharedFlow<MascotId> = _newlyUnlockedMascot.asSharedFlow()

        private val _triggerMascotBounce = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
        val triggerMascotBounce: SharedFlow<Unit> = _triggerMascotBounce.asSharedFlow()

        private val _openMascotPicker = MutableStateFlow<MascotId?>(null)
        val openMascotPicker: StateFlow<MascotId?> = _openMascotPicker.asStateFlow()

        private val _hasNewMascot = MutableStateFlow(false)
        val hasNewMascot: StateFlow<Boolean> = _hasNewMascot.asStateFlow()

        private val _triggerInAppReview = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
        val triggerInAppReview: SharedFlow<Unit> = _triggerInAppReview.asSharedFlow()

        private val _importResult = MutableStateFlow<ImportResult?>(null)
        val importResult: StateFlow<ImportResult?> = _importResult.asStateFlow()

        // An explicit event, not a value the caller watches for changes — Replay Tutorial needs
        // to work even when onboardingSeen is already false (e.g. the user backed out mid-flow
        // without finishing), and a plain settings-change collector would see no change to react
        // to in that case since StateFlow suppresses emissions of equal values.
        private val _requestOnboarding = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
        val requestOnboarding: SharedFlow<Unit> = _requestOnboarding.asSharedFlow()

        data class ImportResult(
            val message: String,
            val isError: Boolean,
        )

        fun triggerMascotPickerFor(id: MascotId) {
            _openMascotPicker.value = id
        }

        fun consumeMascotPickerId() {
            _openMascotPicker.value = null
        }

        fun clearNewMascotBadge() {
            _hasNewMascot.value = false
        }

        fun clearImportResult() {
            _importResult.value = null
        }

        fun saveTask(
            task: TaskEntity,
            rewardLinks: Map<Long, Pair<Boolean, Boolean>> = emptyMap(),
        ) {
            viewModelScope.launch {
                val taskId = repository.upsertTask(task)
                if (task.id == 0L) {
                    _pendingTaskId.value = taskId
                    rewardLinks.forEach { (rewardId, flags) ->
                        if (rewardId != 0L) repository.addTaskToReward(rewardId, taskId, flags.first, flags.second)
                    }
                } else {
                    repository.updateTaskRewards(task.id, rewardLinks)
                }
                refreshWidgets()
            }
        }

        fun consumePendingTaskId() {
            _pendingTaskId.value = null
        }

        fun consumePendingRewardId() {
            _pendingRewardId.value = null
        }

        fun saveReward(
            rewardId: Long,
            name: String,
            cost: Int,
            description: String,
            icon: String,
            tasks: List<Triple<Long, Boolean, Boolean>>,
        ) {
            viewModelScope.launch {
                val reward =
                    if (rewardId == 0L) {
                        RewardEntity(name = name, cost = cost, description = description, icon = icon)
                    } else {
                        repository.getRewardOrNull(rewardId)?.copy(name = name, cost = cost, description = description, icon = icon)
                    }
                // reward is null only if it was deleted elsewhere (e.g. this screen was left open
                // in the background while the reward was deleted from Reward Detail) between
                // opening this screen and saving — no-ops rather than erroring since there's
                // nothing sensible left to save over.
                if (reward != null) {
                    val id = repository.upsertReward(reward)
                    repository.saveRewardTasks(id, tasks)
                    if (rewardId == 0L) _pendingRewardId.value = id
                    refreshWidgets()
                }
            }
        }

        fun logTask(
            task: TaskEntity,
            rewardId: Long,
            detail: String,
        ) {
            viewModelScope.launch {
                repository.logCompletion(task, rewardId, detail)
                refreshWidgets()
            }
        }

        fun claimReward(
            rewardId: Long,
            startOver: Boolean,
        ) {
            viewModelScope.launch {
                val isFirstClaim = uiState.value.historyEntries.isEmpty()
                repository.claimReward(rewardId, startOver)
                if (isFirstClaim) _triggerInAppReview.tryEmit(Unit)
                refreshWidgets()
                checkAndUnlockMascots(pendingClaim = true)
                _triggerMascotBounce.tryEmit(Unit)
            }
        }

        private suspend fun checkAndUnlockMascots(
            pendingClaim: Boolean = false,
            silent: Boolean = false,
        ) {
            // settings starts at the AppSettings() seed until the real DataStore value loads (see
            // settingsLoaded's definition above) — reading unlockedMascotIds before that resolves
            // would treat every already-unlocked mascot as newly unlocked, firing a spurious
            // celebration on cold start.
            settingsLoaded.first { it }
            val state = uiState.value
            val current = settings.value.unlockedMascotIds
            val newlyUnlocked =
                Mascots.computeNewlyUnlocked(
                    totalClaims = state.historyEntries.size + if (pendingClaim) 1 else 0,
                    totalPoints = state.allLogs.sumOf { it.points },
                    totalTasks = state.allLogs.size,
                    alreadyUnlocked = current,
                )
            if (newlyUnlocked.isNotEmpty()) {
                settingsRepository.updateUnlockedMascots(current + newlyUnlocked)
                if (!silent) {
                    _newlyUnlockedMascot.emit(newlyUnlocked.first())
                    _hasNewMascot.value = true
                }
            }
        }

        // Best-effort only — a widget update failure (e.g. no widget currently placed) should
        // never interrupt the data mutation that triggered it.
        private suspend fun refreshWidgets() {
            try {
                EarnItGlanceWidget().updateAll(context)
            } catch (_: Exception) {
            }
        }

        fun addTaskToReward(
            rewardId: Long,
            taskId: Long,
            isMandatory: Boolean,
            isRepeatable: Boolean,
        ) {
            viewModelScope.launch {
                repository.addTaskToReward(rewardId, taskId, isMandatory, isRepeatable)
                refreshWidgets()
            }
        }

        fun deleteTask(
            taskId: Long,
            onComplete: () -> Unit,
        ) = launchAndComplete(onComplete) {
            repository.deleteTask(taskId)
            refreshWidgets()
        }

        fun deleteReward(
            rewardId: Long,
            onComplete: () -> Unit,
        ) = launchAndComplete(onComplete) {
            repository.deleteReward(rewardId)
            refreshWidgets()
        }

        // Shared shape behind every mutation that just runs a suspend block and then signals
        // completion — collapses the repeated viewModelScope.launch { ...; onComplete() }
        // boilerplate that would otherwise appear at each call site.
        private fun launchAndComplete(
            onComplete: () -> Unit = {},
            block: suspend () -> Unit,
        ) {
            viewModelScope.launch {
                block()
                onComplete()
            }
        }

        fun updateRewardsOrder(orderedIds: List<Long>) {
            viewModelScope.launch { repository.updateRewardsSortOrder(orderedIds) }
        }

        fun updateTasksOrder(orderedIds: List<Long>) {
            viewModelScope.launch { repository.updateTasksSortOrder(orderedIds) }
        }

        fun copyRewardFromEntry(
            entryId: Long,
            onComplete: (outcome: CopyRewardOutcome?) -> Unit,
        ) {
            viewModelScope.launch {
                val outcome = repository.copyRewardFromEntry(entryId, settings.value.maxRewardCount)
                onComplete(outcome)
            }
        }

        fun exportToFile(
            context: Context,
            uri: Uri,
            onComplete: (Boolean) -> Unit,
        ) {
            viewModelScope.launch {
                runCatching { repository.exportToFile(context, uri) }
                    .onSuccess { onComplete(true) }
                    .onFailure { onComplete(false) }
            }
        }

        fun importFromFile(
            context: Context,
            uri: Uri,
            replace: Boolean,
            onComplete: (String?) -> Unit = {},
        ) {
            viewModelScope.launch {
                runCatching { repository.importFromFile(context, uri, replace) }
                    .onSuccess {
                        val successMsg = if (replace) Strings.DATA_IMPORT_SUCCESS else Strings.DATA_IMPORT_MERGE_SUCCESS
                        _importResult.value = ImportResult(successMsg, false)
                        onComplete(null)
                        // Seed unlocked mascots silently so the startup check finds nothing new.
                        uiState.drop(1).first()
                        checkAndUnlockMascots(silent = true)
                    }.onFailure { e ->
                        val errorMsg =
                            when (e) {
                                is ImportFileTooLargeException -> Strings.IMPORT_ERROR_TOO_LARGE
                                is ImportWrongFileTypeException -> Strings.IMPORT_ERROR_WRONG_TYPE
                                is ImportInvalidJsonException -> Strings.IMPORT_ERROR_INVALID_JSON
                                is ImportWrongSchemaException -> Strings.IMPORT_ERROR_WRONG_SCHEMA
                                is ImportUnreadableException -> Strings.IMPORT_ERROR_UNREADABLE
                                else -> Strings.DATA_IMPORT_FAIL
                            }
                        _importResult.value = ImportResult(errorMsg, true)
                        onComplete(errorMsg)
                    }
            }
        }

        fun computeAutoPoints(
            time: Int,
            difficulty: Int,
            preparation: Int,
        ): Int = TaskEntity.computeAutoPoints(time, difficulty, preparation)

        // ── Settings ──────────────────────────────────────────────────────────────

        fun updateColorScheme(scheme: AppColorScheme) {
            viewModelScope.launch { settingsRepository.updateColorScheme(scheme) }
        }

        fun updateNotesMandatory(mandatory: Boolean) {
            viewModelScope.launch { settingsRepository.updateNotesMandatory(mandatory) }
        }

        fun updateMaxRewardCount(count: Int) {
            viewModelScope.launch { settingsRepository.updateMaxRewardCount(count) }
        }

        fun updateNickname(name: String) {
            viewModelScope.launch { settingsRepository.updateNickname(name) }
        }

        fun updateSelectedMascot(id: MascotId?) {
            viewModelScope.launch { settingsRepository.updateSelectedMascot(id) }
        }

        fun updateShowQuote(show: Boolean) {
            viewModelScope.launch { settingsRepository.updateShowQuote(show) }
        }

        fun markOnboardingSeen() {
            viewModelScope.launch { settingsRepository.markOnboardingSeen() }
        }

        fun replayOnboarding() {
            onboardingStep = OnboardingStep.Intro
            viewModelScope.launch {
                settingsRepository.resetOnboarding()
                _requestOnboarding.emit(Unit)
            }
        }

        fun updateUseRandomNickname(use: Boolean) {
            viewModelScope.launch { settingsRepository.updateUseRandomNickname(use) }
        }

        fun updateCloudBackupEnabled(enabled: Boolean) {
            viewModelScope.launch { settingsRepository.updateCloudBackupEnabled(enabled) }
        }

        fun toggleTasksGroupView() {
            viewModelScope.launch {
                settingsRepository.updateTasksGroupView(!settings.value.tasksGroupView)
            }
        }

        fun refreshNickname() {
            sessionNickname = randomNicknames.random()
            viewModelScope.launch { settingsRepository.updateUseRandomNickname(true) }
        }

        // ── Cleanup ───────────────────────────────────────────────────────────────

        fun clearAllLogs(onComplete: () -> Unit = {}) = launchAndComplete(onComplete) { repository.clearAllLogs() }

        fun clearAllTasks(onComplete: () -> Unit = {}) = launchAndComplete(onComplete) { repository.clearAllTasks() }

        fun clearAllRewards(onComplete: () -> Unit = {}) = launchAndComplete(onComplete) { repository.clearAllRewards() }

        fun clearAll(onComplete: () -> Unit = {}) =
            launchAndComplete(onComplete) {
                repository.clearAll()
                settingsRepository.resetForWipeEverything()
            }

        fun importTemplate(
            template: TaskTemplate,
            cleanSlate: Boolean,
            onDone: (skipped: List<String>) -> Unit = {},
        ) {
            viewModelScope.launch { onDone(repository.importTemplate(template, cleanSlate)) }
        }

        fun enableDevMode() {
            viewModelScope.launch { settingsRepository.enableDevMode() }
        }

        fun disableDevMode() {
            viewModelScope.launch { settingsRepository.disableDevMode() }
        }

        fun bounceMascot() {
            _triggerMascotBounce.tryEmit(Unit)
        }

        // TEST DATA — only visible when dev mode enabled
        fun seedFullTestData() {
            viewModelScope.launch { repository.seedFullTestData() }
        }

        fun debugBackdateLastLog(
            hoursAgo: Int,
            onComplete: () -> Unit = {},
        ) = launchAndComplete(onComplete) { repository.debugBackdateLastLog(hoursAgo) }

        fun debugGetLastLogIdleHours(onResult: (Long?) -> Unit) {
            viewModelScope.launch {
                val timestamp = repository.debugGetLastLogTimestamp()
                onResult(timestamp?.let { TimeUnit.MILLISECONDS.toHours(System.currentTimeMillis() - it) })
            }
        }

        fun runStartupUnlockCheck() {
            viewModelScope.launch { checkAndUnlockMascots(pendingClaim = false) }
        }
    }
