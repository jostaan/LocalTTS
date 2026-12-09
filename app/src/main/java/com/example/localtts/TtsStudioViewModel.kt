package com.example.localtts

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.localtts.data.AppDatabase
import com.example.localtts.data.ModelProfile
import com.example.localtts.data.PreferencesStore
import com.example.localtts.data.QuickPhrase
import com.example.localtts.data.ReadingHistoryItem
import com.example.localtts.data.UserTtsSettings
import com.example.localtts.engine.EngineRuntimeState
import com.example.localtts.engine.SmartSentenceSplitter
import com.example.localtts.engine.SystemTtsHelper
import com.example.localtts.engine.TtsEngineManager
import com.example.localtts.engine.WavExporter
import com.example.localtts.models.ModelInstallState
import com.example.localtts.models.ModelPackageInstaller
import com.example.localtts.models.PresetModelSource
import com.example.localtts.service.PlaybackController
import com.example.localtts.service.PlaybackState
import com.example.localtts.service.PlaybackStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

enum class StudioTab {
    STUDIO,
    VOICES,
    LIBRARY
}

data class ExportProgressState(
    val isExporting: Boolean = false,
    val currentSentence: Int = 0,
    val totalSentences: Int = 0
)

sealed interface OneShotEffect {
    data class ShareWavIntent(val intent: Intent) : OneShotEffect
    data class LaunchSaveWavDocument(val suggestedFileName: String) : OneShotEffect
    data class ShowMessage(val message: String) : OneShotEffect
}

private data class UiLocalInputs(
    val selectedTab: StudioTab = StudioTab.STUDIO,
    val editorText: String = "",
    val sentenceCount: Int = 0,
    val urlInput: String = "",
    val historyQuery: String = "",
    val historyPinnedOnly: Boolean = false,
    val isSystemDefaultTts: Boolean = false,
    val exportProgress: ExportProgressState = ExportProgressState()
)

data class StudioUiState(
    val selectedTab: StudioTab = StudioTab.STUDIO,
    val editorText: String = "",
    val sentenceCount: Int = 0,
    val urlInput: String = "",
    val historyQuery: String = "",
    val historyPinnedOnly: Boolean = false,
    val isSystemDefaultTts: Boolean = false,
    val settings: UserTtsSettings = UserTtsSettings(),
    val engineState: EngineRuntimeState = EngineRuntimeState(),
    val installedModels: List<ModelProfile> = emptyList(),
    val speakerLabels: Map<Int, String> = emptyMap(),
    val installState: ModelInstallState = ModelInstallState.Idle,
    val playbackState: PlaybackState = PlaybackState(),
    val historyItems: List<ReadingHistoryItem> = emptyList(),
    val exportProgress: ExportProgressState = ExportProgressState()
)

class TtsStudioViewModel(application: Application) : AndroidViewModel(application) {
    private val appContext = application.applicationContext
    private val db = AppDatabase.get(appContext)
    private val modelDao = db.modelProfileDao()
    private val historyDao = db.readingHistoryDao()
    private val prefs = PreferencesStore(appContext)
    private val installer = ModelPackageInstaller(appContext)

    private val defaultPreviewText = appContext.getString(R.string.preview_default_text)
    private val localInputs = MutableStateFlow(
        UiLocalInputs(
            editorText = defaultPreviewText,
            sentenceCount = SmartSentenceSplitter.split(defaultPreviewText).size
        )
    )
    private val _effects = MutableSharedFlow<OneShotEffect>(extraBufferCapacity = 8)
    val effects: SharedFlow<OneShotEffect> = _effects.asSharedFlow()

    private var installJob: Job? = null
    private var pendingWavFileForSave: File? = null
    private var cachedSpeakerProfileId: String? = null
    private var cachedSpeakerLabels: Map<Int, String> = emptyMap()

    val uiState: StateFlow<StudioUiState> = combine(
        localInputs,
        prefs.settingsFlow,
        TtsEngineManager.state,
        modelDao.observeAll(),
        installer.installState,
        PlaybackController.state,
        historyDao.observeAll()
    ) { values ->
        val inputs = values[0] as UiLocalInputs
        val settings = values[1] as UserTtsSettings
        val engine = values[2] as EngineRuntimeState
        @Suppress("UNCHECKED_CAST")
        val models = values[3] as List<ModelProfile>
        val install = values[4] as ModelInstallState
        val playback = values[5] as PlaybackState
        @Suppress("UNCHECKED_CAST")
        val history = values[6] as List<ReadingHistoryItem>

        val filteredHistory = history.filter { item ->
            val matchesPin = !inputs.historyPinnedOnly || item.isPinned
            val q = inputs.historyQuery.trim()
            val matchesQuery = q.isEmpty() ||
                item.text.contains(q, ignoreCase = true) ||
                item.previewTitle.contains(q, ignoreCase = true)
            matchesPin && matchesQuery
        }

        val activeId = engine.activeProfile?.id
        if (activeId != cachedSpeakerProfileId) {
            cachedSpeakerProfileId = activeId
            cachedSpeakerLabels = TtsEngineManager.parseSpeakerMap(engine.activeProfile)
        }

        StudioUiState(
            selectedTab = inputs.selectedTab,
            editorText = inputs.editorText,
            sentenceCount = inputs.sentenceCount,
            urlInput = inputs.urlInput,
            historyQuery = inputs.historyQuery,
            historyPinnedOnly = inputs.historyPinnedOnly,
            isSystemDefaultTts = inputs.isSystemDefaultTts,
            settings = settings,
            engineState = engine,
            installedModels = models,
            speakerLabels = cachedSpeakerLabels,
            installState = install,
            playbackState = playback,
            historyItems = filteredHistory,
            exportProgress = inputs.exportProgress
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = StudioUiState(
            editorText = appContext.getString(R.string.preview_default_text)
        )
    )

    init {
        viewModelScope.launch(Dispatchers.IO) {
            TtsEngineManager.ensureLoaded(appContext)
        }
        refreshSystemDefaultStatus()
    }

    fun refreshSystemDefaultStatus() {
        viewModelScope.launch {
            val isDefault = runCatching {
                SystemTtsHelper.isLocalTtsDefaultEngine(appContext)
            }.getOrDefault(false)
            localInputs.update { it.copy(isSystemDefaultTts = isDefault) }
        }
    }

    fun selectTab(tab: StudioTab) {
        localInputs.update { it.copy(selectedTab = tab) }
    }

    fun updateEditorText(text: String) {
        val count = SmartSentenceSplitter.split(text).size
        localInputs.update { it.copy(editorText = text, sentenceCount = count) }
    }

    fun updateUrlInput(url: String) {
        localInputs.update { it.copy(urlInput = url) }
    }

    fun updateHistoryQuery(query: String) {
        localInputs.update { it.copy(historyQuery = query) }
    }

    fun toggleHistoryPinnedFilter() {
        localInputs.update { it.copy(historyPinnedOnly = !it.historyPinnedOnly) }
    }

    fun updateSpeed(speed: Float) {
        viewModelScope.launch {
            prefs.setSpeechSpeed(speed)
        }
    }

    fun selectSpeaker(sid: Int) {
        viewModelScope.launch {
            prefs.setActiveSpeakerId(sid)
        }
    }

    fun testSpeakerSample(sid: Int) {
        viewModelScope.launch {
            prefs.setActiveSpeakerId(sid)
            val state = uiState.value
            val profile = state.engineState.activeProfile
            if (profile == null) {
                _effects.emit(OneShotEffect.ShowMessage(appContext.getString(R.string.error_no_model)))
                return@launch
            }
            val sampleText = appContext.getString(R.string.voices_speaker_sample_text, sid)
            PlaybackController.startReading(
                context = appContext,
                text = sampleText,
                speakerId = sid,
                speed = state.settings.speechSpeed,
                modelName = profile.displayName
            )
        }
    }

    fun activateModel(profile: ModelProfile) {
        if (uiState.value.playbackState.isActive) {
            PlaybackController.stop(appContext)
        }
        viewModelScope.launch {
            val loaded = withContext(Dispatchers.IO) {
                TtsEngineManager.activateProfile(appContext, profile)
            }
            if (loaded == null) {
                val err = TtsEngineManager.state.value.lastError ?: "Không thể nạp mô hình ${profile.displayName}"
                _effects.emit(OneShotEffect.ShowMessage(err))
            }
        }
    }

    fun deleteModel(profile: ModelProfile) {
        if (uiState.value.playbackState.isActive) {
            PlaybackController.stop(appContext)
        }
        viewModelScope.launch(Dispatchers.IO) {
            TtsEngineManager.unloadIfActive(profile.id)
            File(profile.directoryPath).deleteRecursively()
            modelDao.deleteById(profile.id)

            val remaining = modelDao.getAll()
            val next = remaining.firstOrNull()
            if (next != null) {
                TtsEngineManager.activateProfile(appContext, next)
            } else {
                prefs.setActiveModel(null, 0)
            }
        }
    }

    fun startOrTogglePlayback() {
        val state = uiState.value
        when (state.playbackState.status) {
            PlaybackStatus.PLAYING, PlaybackStatus.BUFFERING -> PlaybackController.pause(appContext)
            PlaybackStatus.PAUSED -> PlaybackController.resume(appContext)
            PlaybackStatus.IDLE -> startNewPlayback(state.editorText)
        }
    }

    fun startNewPlayback(text: String) {
        val state = uiState.value
        val activeProfile = state.engineState.activeProfile
        if (activeProfile == null && state.installedModels.isEmpty()) {
            _effects.tryEmit(OneShotEffect.ShowMessage(appContext.getString(R.string.error_no_model)))
            localInputs.update { it.copy(selectedTab = StudioTab.VOICES) }
            return
        }
        val sentences = SmartSentenceSplitter.split(text)
        if (sentences.isEmpty()) {
            _effects.tryEmit(OneShotEffect.ShowMessage(appContext.getString(R.string.error_empty_text)))
            return
        }

        val modelName = activeProfile?.displayName ?: state.installedModels.first().displayName
        val speakerId = state.settings.activeSpeakerId
        val speed = state.settings.speechSpeed

        viewModelScope.launch(Dispatchers.IO) {
            saveHistoryEntry(text.trim(), modelName, speakerId, speed)
        }

        PlaybackController.startReading(
            context = appContext,
            text = text,
            speakerId = speakerId,
            speed = speed,
            modelName = modelName
        )
    }

    fun pausePlayback() = PlaybackController.pause(appContext)
    fun resumePlayback() = PlaybackController.resume(appContext)
    fun stopPlayback() = PlaybackController.stop(appContext)
    fun previousSentence() = PlaybackController.previousSentence(appContext)
    fun nextSentence() = PlaybackController.nextSentence(appContext)

    fun handleIncomingSharedText(sharedText: String) {
        val clean = sharedText.trim()
        if (clean.isEmpty()) return
        val count = SmartSentenceSplitter.split(clean).size
        localInputs.update {
            it.copy(
                selectedTab = StudioTab.STUDIO,
                editorText = clean,
                sentenceCount = count
            )
        }
        _effects.tryEmit(OneShotEffect.ShowMessage(appContext.getString(R.string.message_shared_text_loaded)))
    }

    fun downloadPreset(preset: PresetModelSource) {
        localInputs.update { it.copy(urlInput = preset.downloadUrl) }
        downloadFromUrl(preset.downloadUrl, preset.name)
    }

    fun downloadFromUrl(rawUrl: String = uiState.value.urlInput, customName: String? = null) {
        val url = rawUrl.trim()
        if (url.isEmpty()) {
            _effects.tryEmit(OneShotEffect.ShowMessage("Vui lòng nhập liên kết Hugging Face hoặc GitHub"))
            return
        }
        if (installJob?.isActive == true) return
        if (uiState.value.playbackState.isActive) PlaybackController.stop(appContext)

        installJob = viewModelScope.launch {
            runCatching {
                installer.installFromUrl(url, customName)
            }.onSuccess { profile ->
                _effects.emit(
                    OneShotEffect.ShowMessage(
                        appContext.getString(R.string.download_success, profile.displayName)
                    )
                )
            }.onFailure { err ->
                if (err !is kotlinx.coroutines.CancellationException) {
                    _effects.emit(OneShotEffect.ShowMessage(err.message ?: "Tải mô hình thất bại"))
                }
            }
        }
    }

    fun cancelDownload() {
        installJob?.cancel()
        installJob = null
        installer.resetState()
    }

    fun importFromSafFolder(uri: Uri) {
        if (installJob?.isActive == true) return
        if (uiState.value.playbackState.isActive) PlaybackController.stop(appContext)
        installJob = viewModelScope.launch {
            runCatching {
                installer.importFromSafFolder(uri)
            }.onSuccess { profile ->
                _effects.emit(
                    OneShotEffect.ShowMessage(
                        appContext.getString(R.string.download_success, profile.displayName)
                    )
                )
            }.onFailure { err ->
                _effects.emit(OneShotEffect.ShowMessage(err.message ?: "Không thể nhập thư mục model"))
            }
        }
    }

    fun importFromSafArchive(uri: Uri) {
        if (installJob?.isActive == true) return
        if (uiState.value.playbackState.isActive) PlaybackController.stop(appContext)
        installJob = viewModelScope.launch {
            runCatching {
                installer.importFromSafArchive(uri)
            }.onSuccess { profile ->
                _effects.emit(
                    OneShotEffect.ShowMessage(
                        appContext.getString(R.string.download_success, profile.displayName)
                    )
                )
            }.onFailure { err ->
                _effects.emit(OneShotEffect.ShowMessage(err.message ?: "Không thể giải nén gói model"))
            }
        }
    }

    fun exportWavAndShare() {
        exportWavInternal(forSaveDialog = false)
    }

    fun exportWavAndSave() {
        exportWavInternal(forSaveDialog = true)
    }

    private fun exportWavInternal(forSaveDialog: Boolean) {
        val state = uiState.value
        if (state.exportProgress.isExporting) return
        if (state.engineState.activeProfile == null && state.installedModels.isEmpty()) {
            _effects.tryEmit(OneShotEffect.ShowMessage(appContext.getString(R.string.error_no_model)))
            return
        }
        val text = state.editorText
        if (SmartSentenceSplitter.split(text).isEmpty()) {
            _effects.tryEmit(OneShotEffect.ShowMessage(appContext.getString(R.string.error_empty_text)))
            return
        }

        viewModelScope.launch {
            localInputs.update {
                it.copy(exportProgress = ExportProgressState(isExporting = true, currentSentence = 0, totalSentences = 1))
            }
            runCatching {
                WavExporter.exportToCacheWav(
                    context = appContext,
                    text = text,
                    speakerId = state.settings.activeSpeakerId,
                    speed = state.settings.speechSpeed
                ) { cur, tot ->
                    localInputs.update {
                        it.copy(exportProgress = ExportProgressState(isExporting = true, currentSentence = cur, totalSentences = tot))
                    }
                }
            }.onSuccess { wavFile ->
                localInputs.update { it.copy(exportProgress = ExportProgressState()) }
                if (forSaveDialog) {
                    pendingWavFileForSave = wavFile
                    _effects.emit(OneShotEffect.LaunchSaveWavDocument("localtts_${System.currentTimeMillis()}.wav"))
                } else {
                    val shareIntent = WavExporter.buildShareIntent(
                        appContext,
                        wavFile,
                        appContext.getString(R.string.export_share_chooser_title)
                    )
                    _effects.emit(OneShotEffect.ShareWavIntent(shareIntent))
                }
            }.onFailure { err ->
                localInputs.update { it.copy(exportProgress = ExportProgressState()) }
                _effects.emit(OneShotEffect.ShowMessage(err.message ?: "Xuất WAV thất bại"))
            }
        }
    }

    fun completeSaveWavToUri(destUri: Uri) {
        val src = pendingWavFileForSave ?: return
        pendingWavFileForSave = null
        viewModelScope.launch {
            runCatching {
                WavExporter.copyFileToUri(appContext, src, destUri)
            }.onSuccess {
                _effects.emit(OneShotEffect.ShowMessage(appContext.getString(R.string.export_success_saved)))
            }.onFailure { err ->
                _effects.emit(OneShotEffect.ShowMessage(err.message ?: "Lưu tệp WAV thất bại"))
            }
        }
    }

    fun applyQuickPhrase(phrase: QuickPhrase, playImmediately: Boolean = false) {
        val count = SmartSentenceSplitter.split(phrase.text).size
        localInputs.update {
            it.copy(
                selectedTab = StudioTab.STUDIO,
                editorText = phrase.text,
                sentenceCount = count
            )
        }
        if (playImmediately) {
            startNewPlayback(phrase.text)
        }
    }

    fun loadHistoryItem(item: ReadingHistoryItem, playImmediately: Boolean = false) {
        val count = SmartSentenceSplitter.split(item.text).size
        localInputs.update {
            it.copy(
                selectedTab = StudioTab.STUDIO,
                editorText = item.text,
                sentenceCount = count
            )
        }
        if (playImmediately) {
            startNewPlayback(item.text)
        }
    }

    fun togglePinHistory(item: ReadingHistoryItem) {
        viewModelScope.launch(Dispatchers.IO) {
            historyDao.setPinned(item.id, !item.isPinned)
        }
    }

    fun deleteHistoryItem(item: ReadingHistoryItem) {
        viewModelScope.launch(Dispatchers.IO) {
            historyDao.deleteById(item.id)
        }
    }

    fun clearUnpinnedHistory() {
        viewModelScope.launch(Dispatchers.IO) {
            historyDao.clearUnpinned()
        }
    }

    private suspend fun saveHistoryEntry(
        text: String,
        modelName: String,
        speakerId: Int,
        speed: Float
    ) {
        val now = System.currentTimeMillis()
        val existing = historyDao.findExact(text)
        if (existing != null) {
            historyDao.touchPlayed(existing.id, now, modelName, speakerId, speed)
        } else {
            val preview = text.lineSequence().firstOrNull()?.take(72).orEmpty().ifBlank { text.take(72) }
            historyDao.insert(
                ReadingHistoryItem(
                    text = text,
                    previewTitle = preview,
                    charCount = text.length,
                    modelName = modelName,
                    speakerId = speakerId,
                    speed = speed,
                    createdAt = now,
                    lastPlayedAt = now
                )
            )
        }
    }
}
