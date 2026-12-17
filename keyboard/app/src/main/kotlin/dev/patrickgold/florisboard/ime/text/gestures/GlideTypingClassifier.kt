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

/**
 * Inherit this to be able to handle gesture typing. Takes in raw pointer data, and
 * spits out what it thinks the gesture is.
 */
internal interface GlideTypingClassifier {
    /**
     * Called to notify gesture classifier that it can add a new point to the gesture.
     *
     * @param position The position to add
     */
    fun addGesturePoint(position: GlideTypingGesture.Detector.Position)

    /** Snapshot input on the UI thread before handing it to a decoder coroutine. */
    fun snapshotGesture(): StatisticalGlideTypingClassifier.Gesture

    /**
     * Generate suggestions to show to the user.
     *
     * @param maxSuggestionCount The maximum number of suggestions that are accepted.
     */
    suspend fun getSuggestions(
        gesture: StatisticalGlideTypingClassifier.Gesture,
        maxSuggestionCount: Int,
    ): List<String>

    fun clear()
}
