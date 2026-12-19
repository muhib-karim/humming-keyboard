/* Humming Core Fast C-ABI Header (Apache-2.0)
 * Exposes Avro-style Bangla phonetic transliteration, Trie+BK-tree fuzzy autocorrect,
 * voice Command-Mode intent parsing, and zero-alloc Energy+ZCR VAD framing.
 */
#ifndef HUMMING_CORE_H
#define HUMMING_CORE_H

#include <stddef.h>
#include <stdint.h>

#ifdef __cplusplus
extern "C" {
#endif

typedef struct HummingAutocorrectHandle HummingAutocorrectHandle;

typedef struct HummingVadRange {
    size_t start;
    size_t end;
} HummingVadRange;

/* Transliterate Latin UTF-8 Avro phonetic input into Bangla UTF-8.
 * Writes up to out_cap bytes and returns required byte length (excluding NUL). */
size_t humming_bangla_transliterate(
    const uint8_t *input_ptr,
    size_t input_len,
    uint8_t *out_ptr,
    size_t out_cap
);

/* Create a Trie + BK-tree autocorrect lexicon from newline-delimited "word\tfreq" UTF-8. */
HummingAutocorrectHandle *humming_autocorrect_new(const uint8_t *lexicon_ptr, size_t lexicon_len);
void humming_autocorrect_free(HummingAutocorrectHandle *handle);

/* Query top-k autocorrect suggestions (tab-delimited UTF-8) within max_dist (1..=2). */
size_t humming_autocorrect_suggest(
    const HummingAutocorrectHandle *handle,
    const uint8_t *word_ptr,
    size_t word_len,
    uint32_t max_dist,
    size_t limit,
    uint8_t *out_ptr,
    size_t out_cap
);

/* Classify voice Command-Mode intent code:
 * 0=none, 1=undo/delete_last, 2=replace, 3=delete_word, 4=capitalize,
 * 5=formal, 6=casual, 7=shorter, 8=bullets, 9=fix_grammar, 10=translate. */
int32_t humming_command_classify(const uint8_t *utterance_ptr, size_t utterance_len);

/* Energy + ZCR VAD framing over mono f32 PCM samples. Returns number of speech ranges written. */
size_t humming_vad_speech_ranges(
    const float *samples_ptr,
    size_t sample_len,
    uint32_t sample_rate,
    float threshold_db,
    uint32_t frame_ms,
    uint32_t min_speech_ms,
    uint32_t padding_ms,
    HummingVadRange *out_ranges,
    size_t out_cap
);

/* Deterministic English spoken-number ITN (UTF-8 in/out).
 * Writes up to out_cap bytes and returns required byte length (excluding NUL). */
size_t humming_spoken_numbers(
    const uint8_t *input_ptr,
    size_t input_len,
    uint8_t *out_ptr,
    size_t out_cap
);

/* Spoken-number ITN with comma-separated UTF-8 protected terms (case-insensitive). */
size_t humming_spoken_numbers_protected(
    const uint8_t *input_ptr,
    size_t input_len,
    const uint8_t *protected_csv_ptr,
    size_t protected_len,
    uint8_t *out_ptr,
    size_t out_cap
);

/* Fast single-pass cleanup (UTF-8 in/out).
 * flags: bit 0 = remove_fillers, bit 1 = remove_repeats, bit 2 = spoken_numbers. */
size_t humming_cleanup_fast(
    const uint8_t *input_ptr,
    size_t input_len,
    uint32_t flags,
    uint8_t *out_ptr,
    size_t out_cap
);

/* Render 7-row scrolling Atelier dot-matrix waveform frame (row-major, cols * 7 floats in [0, 1]).
 * mode: 0 = Idle, 1 = Preparing, 2 = Recording, 3 = Processing.
 * Returns required float count (cols * 7). */
size_t humming_dot_scope_frame(
    const float *levels_ptr,
    size_t levels_len,
    size_t cols,
    uint32_t tick,
    uint32_t mode,
    float *out_alphas,
    size_t out_cap
);

#ifdef __cplusplus
}
#endif

#endif /* HUMMING_CORE_H */
