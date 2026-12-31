/* Humming's TinyASR bridge (core/src/tinyasr_ffi.rs). Link libhumming_core.a built with
 * `--features tinyasr,tinyasr-ffi`.
 *
 * All audio is 16 kHz mono float32. All strings returned here are heap allocated and must be released with
 * humming_tinyasr_string_free(). Every function accepts NULL where a pointer is expected. */
#ifndef HUMMING_TINYASR_H
#define HUMMING_TINYASR_H
#include <stddef.h>
#include <stdint.h>
#ifdef __cplusplus
extern "C" {
#endif

typedef struct TinyAsrEngine TinyAsrEngine;

/* Loads a pack (.tzf, uncompressed) and its Silero VAD (silero_vad.onnx). lid may be NULL; pass tinylid.bin for
 * multi-language packs. Returns NULL and writes the reason into err on failure. */
TinyAsrEngine *humming_tinyasr_load(const char *asr, const char *vad, const char *lid, uint32_t threads,
                                    char *err, size_t err_len);
void humming_tinyasr_free(TinyAsrEngine *engine);

/* Comma-separated language codes of the loaded pack. */
char *humming_tinyasr_languages(const TinyAsrEngine *engine);

/* Language tinylid hears in the audio; empty when no detector is loaded or no speech. */
char *humming_tinyasr_detect(const TinyAsrEngine *engine, const float *samples, size_t n);

/* Transcribes finished audio. lang may be NULL (single-language pack, or tinylid picks one). phrases is an optional
 * newline-separated list of custom words. Returns the text, or NULL on failure. */
char *humming_tinyasr_transcribe(const TinyAsrEngine *engine, const float *samples, size_t n, const char *lang,
                                 uint32_t beam, const char *phrases);

void humming_tinyasr_string_free(char *value);
uint32_t humming_tinyasr_version(void);
uint32_t humming_tinyasr_sample_rate(void);

#ifdef __cplusplus
}
#endif
#endif
