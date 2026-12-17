package com.humming.keyboard

/** Compound developer phrase normalization shared with `core/src/vocab.rs`. */
internal object DevVocab {
    private val phrases = listOf(
        "visual studio code" to "VS Code",
        "web assembly" to "WebAssembly",
        "hugging face" to "Hugging Face",
        "sherpa o n n x" to "sherpa-onnx",
        "type script" to "TypeScript",
        "java script" to "JavaScript",
        "post gres" to "PostgreSQL",
        "post gress" to "PostgreSQL",
        "fast a p i" to "FastAPI",
        "pie torch" to "PyTorch",
        "tensor flow" to "TensorFlow",
        "open a i" to "OpenAI",
        "git hub" to "GitHub",
        "git lab" to "GitLab",
        "next j s" to "Next.js",
        "node j s" to "Node.js",
    )

    fun clean(raw: String, userReplacements: List<Pair<String, String>>): String =
        TextCleanup.replacePhrases(TextCleanup.replacePhrases(raw, userReplacements), phrases)
}
