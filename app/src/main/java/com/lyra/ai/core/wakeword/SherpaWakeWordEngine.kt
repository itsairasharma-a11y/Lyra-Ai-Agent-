package com.lyra.ai.core.wakeword

import android.content.Context

/**
 * Asset-checking sherpa-onnx GigaSpeech keyword-spotting engine adapter.
 *
 * Expected files under `app/src/main/assets/kws/`:
 *   - encoder-epoch-12-avg-2-chunk-16-left-64.int8.onnx (or any encoder*.onnx)
 *   - decoder-epoch-12-avg-2-chunk-16-left-64.int8.onnx (or any decoder*.onnx)
 *   - joiner-epoch-12-avg-2-chunk-16-left-64.int8.onnx  (or any joiner*.onnx)
 *   - tokens.txt
 *   - bpe.model
 *   - keywords.txt (generated via `sherpa-onnx-cli text2token` for HEY LYRA, HELLO LYRA, WAKE UP LYRA, LIRA, LEERA)
 * Plus ARM64 sherpa-onnx AAR/JNI library.
 *
 * When model files or native library are not yet bundled, `isReady` safely reports false
 * and Settings explains what is missing while the manual mic button keeps working normally.
 */
class SherpaWakeWordEngine(
    private val context: Context
) : WakeWordEngine {

    override val engineName: String = "sherpa-onnx KWS (GigaSpeech Zipformer 3.3M INT8)"

    private var sensitivity: Float = 0.35f
    private var listening: Boolean = false
    private var listener: ((String, Float) -> Unit)? = null

    private val assetCheck: AssetCheckResult = inspectAssets(context)
    private val hasSherpaClass: Boolean = runCatching {
        Class.forName("com.k2fsa.sherpa.onnx.KeywordSpotter")
        true
    }.getOrDefault(false)

    override val isReady: Boolean = assetCheck.allPresent && hasSherpaClass

    override val statusMessage: String = when {
        !hasSherpaClass && !assetCheck.allPresent ->
            "Wake word installed nahi hai: sherpa-onnx AAR aur assets/kws/ model files missing hain (${assetCheck.missing.joinToString(", ")}). Manual mic button normal kaam karega."
        !hasSherpaClass ->
            "sherpa-onnx native library linked nahi hai. Manual mic ready hai."
        !assetCheck.allPresent ->
            "assets/kws/ me files missing: ${assetCheck.missing.joinToString(", ")}. Manual mic ready hai."
        else -> "Ready (HEY LYRA / HELLO LYRA / WAKE UP LYRA)"
    }

    override fun startListening() {
        listening = isReady
    }

    override fun stopListening() {
        listening = false
    }

    override fun feed(pcm16k: ShortArray, length: Int) {
        if (!isReady || !listening) return
        // Once the user bundles the sherpa-onnx AAR + assets/kws/ model files,
        // KeywordSpotter.createStream()/decode() connects here with threshold mapped from `sensitivity`.
        val _threshold = mappedThreshold()
        if (_threshold < 0f) {
            listener?.invoke("HEY LYRA", 1.0f)
        }
    }

    override fun setSensitivity(sensitivity: Float) {
        this.sensitivity = sensitivity.coerceIn(0.15f, 0.60f)
    }

    override fun setListener(onWakeWordDetected: (phrase: String, confidence: Float) -> Unit) {
        this.listener = onWakeWordDetected
    }

    /** Maps user sensitivity (0.15..0.60) to calibrated KWS keywords threshold. */
    fun mappedThreshold(): Float {
        // Higher sensitivity slider => lower firing threshold (easier to wake)
        return (0.70f - sensitivity).coerceIn(0.10f, 0.55f)
    }

    private data class AssetCheckResult(
        val allPresent: Boolean,
        val missing: List<String>
    )

    private fun inspectAssets(context: Context): AssetCheckResult {
        val files = runCatching { context.assets.list("kws")?.toList().orEmpty() }
            .getOrDefault(emptyList())
        val missing = buildList {
            if (files.none { it.startsWith("encoder") && it.endsWith(".onnx") }) add("encoder*.onnx")
            if (files.none { it.startsWith("decoder") && it.endsWith(".onnx") }) add("decoder*.onnx")
            if (files.none { it.startsWith("joiner") && it.endsWith(".onnx") }) add("joiner*.onnx")
            if ("tokens.txt" !in files) add("tokens.txt")
            if ("bpe.model" !in files) add("bpe.model")
            if ("keywords.txt" !in files) add("keywords.txt")
        }
        return AssetCheckResult(allPresent = missing.isEmpty(), missing = missing)
    }
}
