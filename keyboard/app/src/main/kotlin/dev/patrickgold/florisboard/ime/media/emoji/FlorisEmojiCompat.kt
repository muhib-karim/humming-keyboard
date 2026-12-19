/*
 * Copyright (C) 2022-2025 The FlorisBoard Contributors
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

package dev.patrickgold.florisboard.ime.media.emoji

import android.annotation.SuppressLint
import android.content.Context
import androidx.emoji2.text.DefaultEmojiCompatConfig
import androidx.emoji2.text.EmojiCompat
import dev.patrickgold.florisboard.lib.devtools.flogError
import dev.patrickgold.florisboard.lib.devtools.flogInfo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Helper object which manages two separate EmojiCompat instances, something EmojiCompat by default does not want us
 * to do for unknown reasons. Additionally we implement a proper loaded callback and a state flow, so the UI can always
 * receive the EmojiCompat instance as soon as it is loaded. This helper still uses the default config and thus relies
 * either on a system font with emoji or Google GMS services with their downloadable font provider.
 *
 * TODO: investigate how AOSP-like ROMs without any GMS services installed handle backwards emoji compatibility. Same
 *  goes for newer Huawei devices, which are subjected to no Google services. (Probably these devices rely on the good
 *  old method of just querying the system painter, which we already use as a fallback in the palette logic).
 *
 * TODO: investigate if having two instances of EmojiCompat has significant memory impact. Based on the docs one
 *  instance has ~300kB, so two should have ~600kB, which should not cause issues.
 *
 * TODO: investigate if having two instances of EmojiCompat causes other logic issues or if there's a better way of
 *  achieving the same result than the current implementation does.
 */
object FlorisEmojiCompat {
    private val flowNoReplace = MutableStateFlow<EmojiCompat?>(null)
    private val flowReplaceAll = MutableStateFlow<EmojiCompat?>(null)

    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    /**
     * Initialize this helper and its EmojiCompat instances with given [context]. Immediately begins loading the emoji
     * metadata in a background thread. After this method has been called, it is safe to call [getAsFlow].
     */
    fun init(context: Context) {
        val app = context.applicationContext
        initInstance(app, replaceAll = false, flowNoReplace)
        initInstance(app, replaceAll = true, flowReplaceAll)
    }

    private fun initInstance(app: Context, replaceAll: Boolean, target: MutableStateFlow<EmojiCompat?>) {
        scope.launch {
            val config = DefaultEmojiCompatConfig.create(app) ?: return@launch
            config.setReplaceAll(replaceAll)
            config.setMetadataLoadStrategy(EmojiCompat.LOAD_STRATEGY_MANUAL)
            val holder = arrayOfNulls<EmojiCompat>(1)
            config.registerInitCallback(object : EmojiCompat.InitCallback() {
                override fun onInitialized() {
                    super.onInitialized()
                    flogInfo { "EmojiCompat(replaceAll=$replaceAll) successfully loaded!" }
                    target.value = holder[0]
                }

                override fun onFailed(throwable: Throwable?) {
                    super.onFailed(throwable)
                    flogError { "EmojiCompat(replaceAll=$replaceAll) failed to load: $throwable" }
                }
            })
            val instance = withContext(Dispatchers.Main.immediate) {
                EmojiCompat.reset(config)
            }
            holder[0] = instance
            instance.load()
        }
    }

    /**
     * Gets the current EmojiCompat instance based on [replaceAll] and sets it as the default instance if
     * [setAsDefaultInstance] is true. Calling this method before [init] will cause an exception to be thrown.
     *
     * @return A state flow providing the latest EmojiCompat instance for given args. The flow may provide null if
     *  EmojiCompat is still loading or if it has failed.
     */
    @SuppressLint("RestrictedApi")
    fun getAsFlow(replaceAll: Boolean, setAsDefaultInstance: Boolean = true): StateFlow<EmojiCompat?> {
        val instanceFlow = if (replaceAll) flowReplaceAll else flowNoReplace
        val instance = instanceFlow.value
        if (setAsDefaultInstance && instance != null) {
            flogInfo { "Set default EmojiCompat instance to $instance(replaceAll=$replaceAll)" }
            // This API is not really supposed to be used by third-party apps, but it is really handy and does
            // exactly what we need, so we suppress the restriction here
            EmojiCompat.reset(instance)
        }
        return instanceFlow
    }
}
