package eu.kanade.tachiyomi.ui.translation

import androidx.compose.runtime.Immutable
import cafe.adriel.voyager.core.model.ScreenModel
import cafe.adriel.voyager.core.model.screenModelScope
import eu.kanade.translation.TranslationManager
import eu.kanade.translation.model.Translation
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import kotlin.time.Duration.Companion.seconds

@Immutable
data class TranslationQueueSection(
    val mangaId: Long,
    val mangaTitle: String,
    val translations: List<Translation>,
)

class TranslationQueueScreenModel(
    private val translationManager: TranslationManager = Injekt.get(),
) : ScreenModel {

    val queueState: StateFlow<List<Translation>> = translationManager.queueState
        .stateIn(screenModelScope, SharingStarted.WhileSubscribed(5.seconds), emptyList())

    val isRunning: StateFlow<Boolean> = translationManager.isRunningFlow
        .stateIn(screenModelScope, SharingStarted.WhileSubscribed(5.seconds), translationManager.isRunning)

    val isPaused: StateFlow<Boolean> = translationManager.isPausedFlow
        .stateIn(screenModelScope, SharingStarted.WhileSubscribed(5.seconds), translationManager.isPaused)

    fun startTranslation() {
        translationManager.startTranslation()
    }

    fun pauseTranslation() {
        translationManager.pauseTranslation()
    }

    fun clearQueue() {
        translationManager.clearQueue()
    }

    fun cancel(translation: Translation) {
        translationManager.cancelQueuedTranslation(translation)
    }

    fun retry(translation: Translation) {
        translationManager.retryTranslation(translation)
    }

    fun reorder(translations: List<Translation>) {
        translationManager.reorderQueue(translations)
    }
}
