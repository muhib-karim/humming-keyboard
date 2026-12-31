package com.humming.keyboard

import java.util.Locale

/** Immutable direct raw file descriptor used to skip on-device archive unpacking. */
data class ModelFile(val name: String, val url: String, val bytes: Long, val sha256: String)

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
    val directFiles: List<ModelFile> = emptyList(),
    val languages: List<String> = listOf("en"),
) {
    enum class Kind { NEMO_CTC, NEMO_TRANSDUCER, TINYASR }

    val transferBytes: Long
        get() = if (directFiles.isNotEmpty()) directFiles.sumOf { it.bytes } else downloadBytes
}
object VoiceModels {
    private const val REL = "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/"
    private const val HF = "https://huggingface.co/csukuangfj/"
    private const val BEST_HF =
        HF + "sherpa-onnx-nemo-parakeet-tdt-0.6b-v2-int8/resolve/1ab9323565ddb038682214b292f588070a538ce2/"
    private const val MULTI_HF =
        HF + "sherpa-onnx-nemo-parakeet-tdt-0.6b-ultra-int8/resolve/402e1190ce85b9793118ee223db21fb0d12f52db/"
    private const val BEST_ENC_BYTES = 652_184_296L
    private const val BEST_DEC_BYTES = 7_257_753L
    private const val BEST_JOIN_BYTES = 1_739_080L
    private const val BEST_TOK_BYTES = 9_384L
    private const val MULTI_ENC_BYTES = 652_282_345L
    private const val MULTI_DEC_BYTES = 11_845_274L
    private const val MULTI_JOIN_BYTES = 6_355_277L
    private const val MULTI_TOK_BYTES = 93_939L
    private val TRANSDUCER_FILES = listOf("encoder.int8.onnx", "decoder.int8.onnx", "joiner.int8.onnx", "tokens.txt")
    private val multilingualLanguages =
        "bg hr cs da nl en et fi fr de el hu it lv lt mt pl pt ro ru sk sl es sv uk".split(' ')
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
        directFiles = listOf(
            ModelFile(
                "encoder.int8.onnx",
                BEST_HF + "encoder.int8.onnx",
                BEST_ENC_BYTES,
                "a32b12d17bbbc309d0686fbbcc2987b5e9b8333a7da83fa6b089f0a2acd651ab",
            ),
            ModelFile(
                "decoder.int8.onnx",
                BEST_HF + "decoder.int8.onnx",
                BEST_DEC_BYTES,
                "b6bb64963457237b900e496ee9994b59294526439fbcc1fecf705b31a15c6b4e",
            ),
            ModelFile(
                "joiner.int8.onnx",
                BEST_HF + "joiner.int8.onnx",
                BEST_JOIN_BYTES,
                "7946164367946e7f9f29a122407c3252b680dbae9a51343eb2488d057c3c43d2",
            ),
            ModelFile(
                "tokens.txt",
                BEST_HF + "tokens.txt",
                BEST_TOK_BYTES,
                "ec182b70dd42113aff6c5372c75cac58c952443eb22322f57bbd7f53977d497d",
            ),
        ),
    )
    val MULTI = VoiceModel(
        id = "multi",
        label = "Multilingual",
        blurb = "Parakeet 0.6B Ultra. Auto-detects 25 European languages, including English. " +
            "Designed for phones with at least 6 GB RAM.",
        url = REL + "sherpa-onnx-nemo-parakeet-tdt-0.6b-ultra-int8.tar.bz2",
        downloadBytes = 487_134_290L,
        sha256 = "d216b71d7f628b3f2f2a20ee7ead39ff0b075984959eb4bf6ddf8dc8da737c09",
        dirName = "sherpa-onnx-nemo-parakeet-tdt-0.6b-ultra-int8",
        files = TRANSDUCER_FILES,
        diskBytes = 670_576_835L,
        ramMb = 1_200,
        minRamMb = 5_500,
        kind = VoiceModel.Kind.NEMO_TRANSDUCER,
        werPct = 2.0,
        languages = multilingualLanguages,
        directFiles = listOf(
            ModelFile(
                "encoder.int8.onnx",
                MULTI_HF + "encoder.int8.onnx",
                MULTI_ENC_BYTES,
                "b43072e1b721f18a3df03fcfeb763ff7c4debdf29843598a3aba2f703e2780a3",
            ),
            ModelFile(
                "decoder.int8.onnx",
                MULTI_HF + "decoder.int8.onnx",
                MULTI_DEC_BYTES,
                "1fab98fe6c12aded87d2da66272cc9e148d0a0044ce3850a12fe56302ec4a922",
            ),
            ModelFile(
                "joiner.int8.onnx",
                MULTI_HF + "joiner.int8.onnx",
                MULTI_JOIN_BYTES,
                "8a71aaccfdba3d451775507a889afd2257d2e754463fd81095a8c8f290f924c2",
            ),
            ModelFile(
                "tokens.txt",
                MULTI_HF + "tokens.txt",
                MULTI_TOK_BYTES,
                "d58544679ea4bc6ac563d1f545eb7d474bd6cfa467f0a6e2c1dc1c7d37e3c35d",
            ),
        ),
    )
    val all: List<VoiceModel> = listOf(FAST, BEST, MULTI) + TinyAsrModels.ALL
    private val byIdMap = all.associateBy { it.id }
    fun languages(modelId: String): List<String> = byIdMap[modelId]?.languages ?: emptyList()
    internal fun canDisplayModelEvent(
        offlineSelected: Boolean,
        sessionActive: Boolean,
        selectedModelId: String,
        eventModelId: String,
    ): Boolean = offlineSelected && !sessionActive && selectedModelId == eventModelId
    fun englishCleanup(id: String): Boolean = id != MULTI.id && !id.startsWith("tinyasr-")
    fun byId(id: String?): VoiceModel = byIdMap[id] ?: FAST
    fun fits(m: VoiceModel, totalRamMb: Long): Boolean = totalRamMb <= 0 || totalRamMb >= m.minRamMb
    fun resolve(pickedId: String?, totalRamMb: Long, locale: Locale = Locale.getDefault()): VoiceModel {
        val picked = byId(pickedId)
        if (fits(picked, totalRamMb)) return picked
        return recommended(totalRamMb, locale).let { if (fits(it, totalRamMb)) it else FAST }
    }

    /** The TinyASR pack for the device language: the single-language pack first, else the first pack naming it. */
    fun tinyAsrForLocale(locale: Locale = Locale.getDefault()): VoiceModel? {
        val lang = locale.language.lowercase(Locale.ROOT)
        return TinyAsrModels.ALL.firstOrNull { it.languages == listOf(lang) }
            ?: TinyAsrModels.ALL.firstOrNull { lang in it.languages }
    }

    /**
     * The model this phone should use, from its RAM and the device language. Parakeet when the phone has the RAM for
     * it (Best for English, Multilingual for the 25 European languages); otherwise the TinyASR pack for the language.
     */
    fun recommended(totalRamMb: Long, locale: Locale = Locale.getDefault()): VoiceModel {
        val lang = locale.language.lowercase(Locale.ROOT)
        val tiny = tinyAsrForLocale(locale)
        return if (lang == "en") {
            recommendedEnglish(totalRamMb, tiny)
        } else {
            recommendedOther(totalRamMb, lang in multilingualLanguages, tiny)
        }
    }

    /**
     * The model to dictate with for [language], the active keyboard's language. The chosen model is kept when it
     * supports the language; otherwise the language's own model is used (the TinyASR pack, or Parakeet for English
     * and the 25 European languages when the RAM allows).
     */
    fun forLanguage(
        chosen: VoiceModel,
        language: String,
        totalRamMb: Long,
        ready: (VoiceModel) -> Boolean = { true },
    ): VoiceModel {
        val lang = language.lowercase(Locale.ROOT)
        if (lang.isEmpty() || lang in chosen.languages) return chosen
        val installed = bestInstalledFor(lang, totalRamMb, ready)
        val match = recommended(totalRamMb, Locale(lang))
        return installed ?: match.takeIf { lang in it.languages } ?: chosen
    }

    fun formatBytes(bytes: Long): String = if (bytes >= 1_000_000_000L) {
        String.format(Locale.US, "%.1f GB", bytes / 1e9)
    } else {
        "${(bytes + 500_000) / 1_000_000} MB"
    }
}

/** Every language of a TinyASR pack, for display: its label without the "TinyASR" suffix. */
fun VoiceModel.packTitle(): String = label.removeSuffix(" · TinyASR")

/** One-line description of a TinyASR pack: what it covers and its download size. */
fun VoiceModel.packSummary(): String {
    val coverage = if (languages.size == 1) "Single language" else "${languages.size} languages, auto-detects"
    return "$coverage · ${VoiceModels.formatBytes(transferBytes)}"
}

private fun recommendedEnglish(totalRamMb: Long, tiny: VoiceModel?): VoiceModel {
    val known = totalRamMb > 0L
    return when {
        known && VoiceModels.fits(VoiceModels.BEST, totalRamMb) -> VoiceModels.BEST
        known && VoiceModels.fits(VoiceModels.FAST, totalRamMb) -> VoiceModels.FAST
        known && tiny != null && VoiceModels.fits(tiny, totalRamMb) -> tiny
        else -> VoiceModels.FAST
    }
}

/**
 * The best model for [language] that is already on the phone, or null when none is installed. Prefers the
 * recommended model for that language, then the larger Parakeet models, then the TinyASR packs.
 */
fun bestInstalledFor(language: String, totalRamMb: Long, ready: (VoiceModel) -> Boolean): VoiceModel? {
    val lang = language.lowercase(Locale.ROOT)
    if (lang.isEmpty()) return null
    val wanted = VoiceModels.recommended(totalRamMb, Locale(lang)).takeIf { lang in it.languages }
    val ordered = (listOf(VoiceModels.BEST, VoiceModels.MULTI, VoiceModels.FAST) + TinyAsrModels.ALL)
        .filter { lang in it.languages && VoiceModels.fits(it, totalRamMb) }
    return ordered.firstOrNull { it.id == wanted?.id && ready(it) } ?: ordered.firstOrNull { ready(it) }
}

private fun recommendedOther(totalRamMb: Long, prefersMultilingual: Boolean, tiny: VoiceModel?): VoiceModel {
    val known = totalRamMb > 0L
    return when {
        prefersMultilingual && known && VoiceModels.fits(VoiceModels.MULTI, totalRamMb) -> VoiceModels.MULTI
        tiny != null -> tiny
        known && VoiceModels.fits(VoiceModels.BEST, totalRamMb) -> VoiceModels.BEST
        else -> VoiceModels.FAST
    }
}
