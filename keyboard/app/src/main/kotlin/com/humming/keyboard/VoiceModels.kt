package com.humming.keyboard

import java.util.Locale

/** On-device Parakeet speech models and device-RAM policy (VoiceModelsTest). */
data class VoiceModel(
    val id: String,
    val label: String,
    val blurb: String,
    val url: String,
    val downloadBytes: Long,
    val sha256: String,
    val dirName: String,
    val files: List<String>,
    val diskBytes: Long,
    val ramMb: Int,
    val minRamMb: Int,
    val kind: Kind,
    val werPct: Double,
) {
    enum class Kind { NEMO_CTC, NEMO_TRANSDUCER }
}
object VoiceModels {
    private const val REL = "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/"
    private val TRANSDUCER_FILES = listOf("encoder.int8.onnx", "decoder.int8.onnx", "joiner.int8.onnx", "tokens.txt")
    val FAST = VoiceModel(
        id = "fast",
        label = "Fast",
        blurb = "English. Smallest download and fastest in our benchmark.",
        url = REL + "sherpa-onnx-nemo-parakeet_tdt_ctc_110m-en-36000-int8.tar.bz2",
        downloadBytes = 104_337_827L,
        sha256 = "17f945007b52ccd8b7200ffc7c5652e9e8e961dfdf479cefcabd06cf5703630b",
        dirName = "sherpa-onnx-nemo-parakeet_tdt_ctc_110m-en-36000-int8",
        files = listOf("model.int8.onnx", "tokens.txt"),
        diskBytes = 131_662_124L,
        ramMb = 500,
        minRamMb = 2_500,
        kind = VoiceModel.Kind.NEMO_CTC,
        werPct = 2.7,
    )
    val BEST = VoiceModel(
        id = "best",
        label = "Best",
        blurb = "English. Lowest English benchmark error rate; designed for phones with at least 6 GB RAM.",
        url = REL + "sherpa-onnx-nemo-parakeet-tdt-0.6b-v2-int8.tar.bz2",
        downloadBytes = 482_440_461L,
        sha256 = "6fc4426b54aa549a0019b8a75b8dea59164e71790a37ac56a045ad57f915f714",
        dirName = "sherpa-onnx-nemo-parakeet-tdt-0.6b-v2-int8",
        files = TRANSDUCER_FILES,
        diskBytes = 661_190_513L,
        ramMb = 1_300,
        minRamMb = 5_500,
        kind = VoiceModel.Kind.NEMO_TRANSDUCER,
        werPct = 1.8,
    )
    val MULTI = VoiceModel(
        id = "multi",
        label = "Multilingual",
        blurb = "Auto-detects 25 European languages, including English. Designed for phones with at least 6 GB RAM.",
        url = REL + "sherpa-onnx-nemo-parakeet-tdt-0.6b-v3-int8.tar.bz2",
        downloadBytes = 488_251_891L,
        sha256 = "a2bc508667e1016024d4a335627c1f3d866a0b9e70a2279fed299b18e756e3d1",
        dirName = "sherpa-onnx-nemo-parakeet-tdt-0.6b-v3-int8",
        files = TRANSDUCER_FILES,
        diskBytes = 670_478_772L,
        ramMb = 1_200,
        minRamMb = 5_500,
        kind = VoiceModel.Kind.NEMO_TRANSDUCER,
        werPct = 2.2,
    )
    val all: List<VoiceModel> = listOf(FAST, BEST, MULTI)
    private val byIdMap = all.associateBy { it.id }
    private val multilingualLanguages =
        "bg hr cs da nl en et fi fr de el hu it lv lt mt pl pt ro ru sk sl es sv uk".split(' ')
    fun languages(modelId: String): List<String> = when (modelId) {
        FAST.id, BEST.id -> listOf("en")
        MULTI.id -> multilingualLanguages
        else -> emptyList()
    }
    internal fun canDisplayModelEvent(
        offlineSelected: Boolean,
        sessionActive: Boolean,
        selectedModelId: String,
        eventModelId: String,
    ): Boolean = offlineSelected && !sessionActive && selectedModelId == eventModelId
    fun englishCleanup(id: String): Boolean = id != MULTI.id
    fun byId(id: String?): VoiceModel = byIdMap[id] ?: FAST
    fun fits(m: VoiceModel, totalRamMb: Long): Boolean = totalRamMb <= 0 || totalRamMb >= m.minRamMb
    fun resolve(pickedId: String?, totalRamMb: Long): VoiceModel =
        byId(pickedId).let { if (fits(it, totalRamMb)) it else FAST }
    fun formatBytes(bytes: Long): String = if (bytes >= 1_000_000_000L) {
        String.format(Locale.US, "%.1f GB", bytes / 1e9)
    } else {
        "${(bytes + 500_000) / 1_000_000} MB"
    }
}
