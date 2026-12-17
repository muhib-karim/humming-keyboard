/*
 * Copyright (C) 2025 The FlorisBoard Contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package dev.patrickgold.florisboard.ime.text.gestures

import android.content.Context
import com.humming.keyboard.DictationOutput
import dev.patrickgold.florisboard.FlorisImeService
import dev.patrickgold.florisboard.app.FlorisPreferenceStore
import dev.patrickgold.florisboard.editorInstance
import dev.patrickgold.florisboard.ime.core.Subtype
import dev.patrickgold.florisboard.ime.keyboard.KeyData
import dev.patrickgold.florisboard.ime.keyboard.KeyboardMode
import dev.patrickgold.florisboard.ime.nlp.WordSuggestionCandidate
import dev.patrickgold.florisboard.ime.text.key.KeyCode
import dev.patrickgold.florisboard.ime.text.key.KeyVariation
import dev.patrickgold.florisboard.ime.text.keyboard.TextKey
import dev.patrickgold.florisboard.keyboardManager
import dev.patrickgold.florisboard.nlpManager
import dev.patrickgold.florisboard.subtypeManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.min

/**
 * Handles the [GlideTypingClassifier]. Basically responsible for linking [GlideTypingGesture.Detector]
 * with [GlideTypingClassifier].
 */
class GlideTypingManager(context: Context) : GlideTypingGesture.Listener {
    companion object {
        private const val MAX_SUGGESTION_COUNT = 8
        private const val RETRY_DELAY_MS = 750L
    }

    private val prefs by FlorisPreferenceStore
    private val keyboardManager by context.keyboardManager()
    private val editorInstance by context.editorInstance()
    private val nlpManager by context.nlpManager()
    private val subtypeManager by context.subtypeManager()

    private data class Layout(val subtype: Subtype, val keys: List<GlideKey>)
    private data class InputLocation(val target: DictationOutput.Target, val start: Int, val end: Int)

    private val appContext = context.applicationContext
    private val scope = CoroutineScope(Dispatchers.Main.immediate + SupervisorJob())
    private val preparation = GlideLayoutPreparation<Layout, StatisticalGlideTypingClassifier>()
    private var preparationJob: Job? = null
    private var previewJob: Job? = null
    private val delivery = GlideGestureDelivery<InputLocation>()
    private var admitted: GlideGestureDelivery.Origin<InputLocation>? = null
    val hasActiveGesture: Boolean get() {
        val origin = admitted ?: return false
        val classifier = preparation.ready ?: return false
        return canPublish(classifier, origin)
    }
    private var lastTime = System.currentTimeMillis()

    /** Called only for ACTION_DOWN; readiness later in the same pointer stream does not admit it. */
    fun beginGesture(): Boolean {
        onGlideCancelled()
        val ready = preparation.ready?.subtype == subtypeManager.activeSubtype
        admitted = delivery.begin(inputLocation(), ready)
        return admitted != null
    }

    override fun onGlideComplete(data: GlideTypingGesture.Detector.PointerData) {
        previewJob?.cancel()
        updateSuggestionsAsync(MAX_SUGGESTION_COUNT, commit = true)
        preparation.ready?.clear()
        admitted = null
    }

    override fun onGlideCancelled() {
        previewJob?.cancel()
        preparation.ready?.clear()
        admitted = null
        delivery.invalidate()
    }

    override fun onGlideAddPoint(point: GlideTypingGesture.Detector.Position) {
        val classifier = preparation.ready ?: return
        val origin = admitted ?: return
        if (canPublish(classifier, origin)) {
            classifier.addGesturePoint(point)
            val time = System.currentTimeMillis()
            if (prefs.glide.showPreview.get() && time - lastTime > prefs.glide.previewRefreshDelay.get()) {
                previewJob?.cancel()
                previewJob = updateSuggestionsAsync(1, commit = false)
                lastTime = time
            }
        }
    }

    /** Take only a cheap, immutable snapshot on the UI thread. */
    fun setLayout(keys: List<TextKey>, subtype: Subtype) {
        val geometry = keys.mapNotNull { key ->
            val bounds = key.visibleBounds
            if (!key.isVisible || bounds.width <= 0f || bounds.height <= 0f) {
                null
            } else {
                GlideKey(
                    (key.data as? KeyData)?.code ?: KeyCode.UNSPECIFIED,
                    bounds.center.x,
                    bounds.center.y,
                    bounds.width,
                    bounds.height,
                )
            }
        }
        if (geometry.isEmpty()) {
            clearLayout()
            return
        }
        val request = preparation.request(Layout(subtype, geometry)) ?: return
        preparationJob?.cancel()
        onGlideCancelled()
        preparationJob = scope.launch {
            val result = prepareClassifier(request.layout).recoverCatching { failure ->
                if (failure is CancellationException) throw failure
                delay(RETRY_DELAY_MS)
                prepareClassifier(request.layout).getOrThrow()
            }
            result.onSuccess { classifier ->
                if (classifier != null) preparation.publish(request, classifier)
            }.onFailure {
                if (it is CancellationException) throw it
                android.util.Log.w("HUMMING", "Glide unavailable for this layout after retry", it)
            }
        }
    }

    private suspend fun prepareClassifier(layout: Layout): Result<StatisticalGlideTypingClassifier?> = runCatching {
        withContext(Dispatchers.Default) {
            val words = nlpManager.getListOfWords(layout.subtype)
            if (words.isEmpty()) {
                null
            } else {
                StatisticalGlideTypingClassifier(
                    appContext,
                    layout.subtype,
                    layout.keys,
                    words,
                )
            }
        }
    }

    /** Invalidates both the pending dictionary and suggestions for a hidden or protected layout. */
    fun clearLayout() {
        preparationJob?.cancel()
        onGlideCancelled()
        preparation.clear()
    }

    /**
     * Asks gesture classifier for suggestions and then passes that on to the smartbar.
     * Also commits the most confident suggestion if [commit] is set. All happens on an async executor.
     * NB: only fetches [MAX_SUGGESTION_COUNT] suggestions.
     *
     */
    private fun updateSuggestionsAsync(maxSuggestionsToShow: Int, commit: Boolean): Job? {
        val classifier = preparation.ready
        val origin = admitted
        val gesture = classifier?.snapshotGesture()?.takeUnless { it.isEmpty }
        if (classifier == null || origin == null || gesture == null) return null

        return scope.launch {
            val suggestions = runCatching {
                withContext(Dispatchers.Default) { classifier.getSuggestions(gesture, MAX_SUGGESTION_COUNT) }
            }.getOrElse {
                if (it is CancellationException) throw it
                android.util.Log.w("HUMMING", "Could not decode glide", it)
                emptyList()
            }
            if (canPublish(classifier, origin)) {
                val candidates = glideCandidates(suggestions, maxSuggestionsToShow, commit, keyboardManager::fixCase)
                nlpManager.suggestDirectly(candidates)
                if (commit && suggestions.isNotEmpty()) keyboardManager.commitGesture(suggestions.first())
            }
        }
    }

    private fun canPublish(
        classifier: StatisticalGlideTypingClassifier,
        origin: GlideGestureDelivery.Origin<InputLocation>,
    ): Boolean {
        val sameLayout = preparation.ready === classifier && subtypeManager.activeSubtype == classifier.subtype
        if (!sameLayout) return false
        val state = keyboardManager.activeState
        val acceptsInput = state.keyboardMode == KeyboardMode.CHARACTERS && state.keyVariation != KeyVariation.PASSWORD
        val sameOrigin = delivery.accepts(origin, inputLocation())
        return acceptsInput && prefs.glide.enabled.get() && sameOrigin
    }

    private fun inputLocation(): InputLocation? {
        val target = FlorisImeService.currentDictationTarget ?: return null
        val selection = editorInstance.activeContent.selection
        return InputLocation(target, selection.start, selection.end).takeIf { it.start >= 0 && it.end >= 0 }
    }
}

private fun glideCandidates(
    suggestions: List<String>,
    limit: Int,
    commit: Boolean,
    fixCase: (String) -> String,
): List<WordSuggestionCandidate> = buildList {
    suggestions.subList(
        1.coerceAtMost(min(commit.compareTo(false), suggestions.size)),
        limit.coerceAtMost(suggestions.size),
    ).map(fixCase).forEach {
        add(WordSuggestionCandidate(it, confidence = 1.0))
    }
}
