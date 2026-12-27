package com.lyra.ai.core.wakeword

import android.content.Context
import android.content.res.AssetManager
import com.lyra.ai.core.voice.VoiceDiagnosticsLog
import java.io.File
import java.lang.reflect.Method
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * Real Sherpa-ONNX GigaSpeech Zipformer 3.3M INT8 keyword-spotting engine adapter.
 *
 * Uses reflection against the official `com.k2fsa.sherpa.onnx.KeywordSpotter` AAR API so:
 * - The project compiles cleanly even before CI downloads the `.aar` into `app/libs/`.
 * - When the real `.aar` + KWS model files (`assets/kws/` or `filesDir/kws/`) are present,
 *   actual on-device streaming KWS inference executes via `KeywordSpotter.createStream()`,
 *   `OnlineStream.acceptWaveform()`, `isReady()`, `decode()`, `getResult()`, and `reset()`.
 */
class SherpaWakeWordEngine(
    private val context: Context
) : WakeWordEngine {

    override val engineName: String = "sherpa-onnx KWS (GigaSpeech Zipformer 3.3M INT8)"

    private val lock = Any()
    private val listening = AtomicBoolean(false)
    private val lastTriggerMs = AtomicLong(0L)

    @Volatile
    private var sensitivity: Float = 0.35f
    @Volatile
    private var customKeywords: String = WakeModelManager.DEFAULT_KEYWORDS
    @Volatile
    private var listener: ((String, Float) -> Unit)? = null

    @Volatile
    private var inspection: WakeModelInspection = WakeModelManager.inspect(context)
    @Volatile
    private var hasSherpaClass: Boolean = checkSherpaClassAvailable()
    @Volatile
    private var lastRuntimeError: String? = null

    // Live JNI reflection handles (non-null only when initialized successfully)
    private var spotterInstance: Any? = null
    private var streamInstance: Any? = null
    private var acceptWaveformMethod: Method? = null
    private var isReadyMethod: Method? = null
    private var decodeMethod: Method? = null
    private var getResultMethod: Method? = null
    private var resetMethod: Method? = null
    private var releaseSpotterMethod: Method? = null
    private var releaseStreamMethod: Method? = null
    private var resultKeywordGetter: Method? = null
    private var floatScratch = FloatArray(640)

    override val isReady: Boolean
        get() = inspection.allRequiredPresent && hasSherpaClass && lastRuntimeError == null

    override val statusMessage: String
        get() = when {
            lastRuntimeError != null ->
                "Wake word init error: $lastRuntimeError. Manual mic mode ready hai."
            !hasSherpaClass && !inspection.allRequiredPresent ->
                "sherpa-onnx AAR aur KWS model missing (${inspection.missing.joinToString(", ")}). Manual mic ready hai."
            !hasSherpaClass ->
                "sherpa-onnx AAR linked nahi hai (app/libs/). Manual mic ready hai."
            !inspection.allRequiredPresent ->
                "KWS model files missing: ${inspection.missing.joinToString(", ")}. Manual mic ready hai."
            spotterInstance != null && listening.get() ->
                "Active (${inspection.summaryLabel()}) · threshold ${"%.2f".format(mappedThreshold())}"
            else ->
                "Ready (${inspection.summaryLabel()})"
        }

    fun getInspection(): WakeModelInspection = inspection

    override fun refreshStatus() {
        synchronized(lock) {
            hasSherpaClass = checkSherpaClassAvailable()
            inspection = WakeModelManager.inspect(context)
            lastRuntimeError = null
            if (isReady && listening.get() && spotterInstance == null) {
                initSpotterLocked()
            }
        }
    }

    override fun startListening() {
        synchronized(lock) {
            if (!inspection.allRequiredPresent || !hasSherpaClass) {
                listening.set(false)
                return
            }
            if (spotterInstance == null) {
                initSpotterLocked()
            }
            listening.set(spotterInstance != null && streamInstance != null)
            if (listening.get()) {
                VoiceDiagnosticsLog.info("WakeWord", "Listening started (threshold=${"%.2f".format(mappedThreshold())})")
            }
        }
    }

    override fun stopListening() {
        synchronized(lock) {
            listening.set(false)
            val s = spotterInstance
            val st = streamInstance
            if (s != null && st != null && resetMethod != null) {
                runCatching { resetMethod?.invoke(s, st) }
            }
        }
    }

    override fun feed(pcm16k: ShortArray, length: Int) {
        if (!listening.get() || length <= 0) return
        val count = length.coerceAtMost(pcm16k.size)
        synchronized(lock) {
            val spotter = spotterInstance ?: return
            val stream = streamInstance ?: return
            val accept = acceptWaveformMethod ?: return
            val ready = isReadyMethod ?: return
            val decode = decodeMethod ?: return
            val getResult = getResultMethod ?: return
            val reset = resetMethod ?: return

            if (floatScratch.size != count) {
                floatScratch = FloatArray(count)
            }
            for (i in 0 until count) {
                floatScratch[i] = pcm16k[i] / 32768.0f
            }

            runCatching {
                accept.invoke(stream, floatScratch, SAMPLE_RATE)
                while (ready.invoke(spotter, stream) as? Boolean == true) {
                    decode.invoke(spotter, stream)
                    val resultObj = getResult.invoke(spotter, stream) ?: continue
                    val keyword = (resultKeywordGetter?.invoke(resultObj) as? String).orEmpty().trim()
                    if (keyword.isNotEmpty()) {
                        reset.invoke(spotter, stream)
                        val now = System.currentTimeMillis()
                        val prev = lastTriggerMs.get()
                        if (now - prev >= TRIGGER_COOLDOWN_MS) {
                            lastTriggerMs.set(now)
                            val confidence = (1f - mappedThreshold()).coerceIn(0.4f, 0.99f)
                            VoiceDiagnosticsLog.info("WakeWord", "Detected '$keyword'")
                            listener?.invoke(keyword, confidence)
                        }
                        break
                    }
                }
            }.onFailure { err ->
                lastRuntimeError = err.message ?: "decode failure"
                listening.set(false)
                VoiceDiagnosticsLog.error("WakeWord", "Decode error: ${err.message}")
            }
        }
    }

    override fun setSensitivity(sensitivity: Float) {
        val clamped = sensitivity.coerceIn(0.15f, 0.60f)
        val changed = kotlin.math.abs(this.sensitivity - clamped) >= 0.01f
        this.sensitivity = clamped
        if (changed) {
            synchronized(lock) {
                if (spotterInstance != null) {
                    val wasListening = listening.get()
                    releaseLocked()
                    if (wasListening) {
                        initSpotterLocked()
                        listening.set(spotterInstance != null && streamInstance != null)
                    }
                }
            }
        }
    }

    override fun setKeywords(rawPhrases: String) {
        val clean = rawPhrases.trim()
        if (clean.isEmpty() || clean == customKeywords) return
        customKeywords = clean
        synchronized(lock) {
            if (spotterInstance != null) {
                val wasListening = listening.get()
                releaseLocked()
                if (wasListening) {
                    initSpotterLocked()
                    listening.set(spotterInstance != null && streamInstance != null)
                }
            }
        }
    }

    override fun setListener(onWakeWordDetected: (phrase: String, confidence: Float) -> Unit) {
        this.listener = onWakeWordDetected
    }

    override fun release() {
        synchronized(lock) {
            listening.set(false)
            releaseLocked()
        }
    }

    /** Maps user sensitivity (0.15..0.60) to calibrated KWS keywords threshold. */
    fun mappedThreshold(): Float = (0.70f - sensitivity).coerceIn(0.10f, 0.55f)

    private fun initSpotterLocked() {
        releaseLocked()
        val localDir = WakeModelManager.ensureLocalCopyFromAssets(context, inspection).getOrElse { err ->
            lastRuntimeError = err.message ?: "Model copy failed"
            VoiceDiagnosticsLog.error("WakeWord", lastRuntimeError.orEmpty())
            return
        }

        val encPath = inspection.encoderFile?.let { File(localDir, it).absolutePath } ?: return
        val decPath = inspection.decoderFile?.let { File(localDir, it).absolutePath } ?: return
        val joinPath = inspection.joinerFile?.let { File(localDir, it).absolutePath } ?: return
        val tokensPath = inspection.tokensFile?.let { File(localDir, it).absolutePath } ?: return
        val baseKeywordsFile = inspection.keywordsFile?.let { File(localDir, it) }
        val keywordsFile = WakeModelManager.writeCustomKeywordsFile(context, customKeywords, baseKeywordsFile)

        runCatching {
            val featCls = Class.forName("com.k2fsa.sherpa.onnx.FeatureConfig")
            val featCfg = instantiateWithDefaults(
                featCls,
                mapOf("sampleRate" to SAMPLE_RATE, "featureDim" to FEATURE_DIM)
            )

            val transducerCls = Class.forName("com.k2fsa.sherpa.onnx.OnlineTransducerModelConfig")
            val transducerCfg = instantiateWithDefaults(
                transducerCls,
                mapOf("encoder" to encPath, "decoder" to decPath, "joiner" to joinPath)
            )

            val modelCls = Class.forName("com.k2fsa.sherpa.onnx.OnlineModelConfig")
            val modelCfg = instantiateWithDefaults(
                modelCls,
                mapOf(
                    "transducer" to transducerCfg,
                    "tokens" to tokensPath,
                    "numThreads" to 2,
                    "provider" to "cpu",
                    "debug" to false
                )
            )

            val kwsCfgCls = Class.forName("com.k2fsa.sherpa.onnx.KeywordSpotterConfig")
            val kwsCfg = instantiateWithDefaults(
                kwsCfgCls,
                mapOf(
                    "featConfig" to featCfg,
                    "modelConfig" to modelCfg,
                    "keywordsFile" to keywordsFile.absolutePath,
                    "keywordsScore" to 1.5f,
                    "keywordsThreshold" to mappedThreshold(),
                    "numTrailingBlanks" to 1
                )
            )

            val kwsCls = Class.forName("com.k2fsa.sherpa.onnx.KeywordSpotter")
            val ctor = kwsCls.getConstructor(AssetManager::class.java, kwsCfgCls)
            val spotter = ctor.newInstance(null, kwsCfg)

            val createStreamMethod = kwsCls.getMethod("createStream", String::class.java)
            val stream = createStreamMethod.invoke(spotter, "")
            val streamCls = stream.javaClass

            spotterInstance = spotter
            streamInstance = stream
            acceptWaveformMethod = streamCls.getMethod("acceptWaveform", FloatArray::class.java, Int::class.javaPrimitiveType)
            releaseStreamMethod = runCatching { streamCls.getMethod("release") }.getOrNull()
            isReadyMethod = kwsCls.getMethod("isReady", streamCls)
            decodeMethod = kwsCls.getMethod("decode", streamCls)
            getResultMethod = kwsCls.getMethod("getResult", streamCls)
            resetMethod = kwsCls.getMethod("reset", streamCls)
            releaseSpotterMethod = runCatching { kwsCls.getMethod("release") }.getOrNull()

            val resultCls = getResultMethod?.returnType
            resultKeywordGetter = resultCls?.let {
                runCatching { it.getMethod("getKeyword") }.getOrNull()
            }
            lastRuntimeError = null
            VoiceDiagnosticsLog.info("WakeWord", "KeywordSpotter initialized (${inspection.source.name})")
        }.onFailure { err ->
            val root = err.cause ?: err
            lastRuntimeError = root.message ?: root.javaClass.simpleName
            VoiceDiagnosticsLog.error("WakeWord", "Init failed: $lastRuntimeError")
            releaseLocked()
        }
    }

    private fun releaseLocked() {
        runCatching {
            val st = streamInstance
            if (st != null) releaseStreamMethod?.invoke(st)
        }
        runCatching {
            val sp = spotterInstance
            if (sp != null) releaseSpotterMethod?.invoke(sp)
        }
        streamInstance = null
        spotterInstance = null
        acceptWaveformMethod = null
        isReadyMethod = null
        decodeMethod = null
        getResultMethod = null
        resetMethod = null
        releaseSpotterMethod = null
        releaseStreamMethod = null
        resultKeywordGetter = null
    }

    private fun instantiateWithDefaults(cls: Class<*>, namedValues: Map<String, Any>): Any {
        // Prefer setting fields via full Kotlin constructor or zero-arg constructor + setters.
        val zeroArg = cls.constructors.firstOrNull { it.parameterCount == 0 }
        if (zeroArg != null) {
            val instance = zeroArg.newInstance()
            namedValues.forEach { (name, value) ->
                setProperty(instance, name, value)
            }
            return instance
        }
        val ctor = cls.constructors.maxByOrNull { it.parameterCount }
            ?: error("No constructor found for ${cls.simpleName}")
        val args = ctor.parameterTypes.map { type ->
            namedValues.values.firstOrNull { isAssignable(type, it.javaClass) }
                ?: defaultFor(type)
        }.toTypedArray()
        val instance = ctor.newInstance(*args)
        namedValues.forEach { (name, value) ->
            setProperty(instance, name, value)
        }
        return instance
    }

    private fun setProperty(target: Any, name: String, value: Any) {
        val setterName = "set" + name.replaceFirstChar { it.uppercaseChar() }
        val setter = target.javaClass.methods.firstOrNull {
            it.name == setterName && it.parameterCount == 1 && isAssignable(it.parameterTypes[0], value.javaClass)
        }
        if (setter != null) {
            runCatching { setter.invoke(target, value) }
            return
        }
        runCatching {
            val field = target.javaClass.getDeclaredField(name)
            field.isAccessible = true
            field.set(target, value)
        }
    }

    private fun isAssignable(target: Class<*>, actual: Class<*>): Boolean {
        if (target.isAssignableFrom(actual)) return true
        return (target == Int::class.javaPrimitiveType && actual == Int::class.javaObjectType) ||
            (target == Float::class.javaPrimitiveType && actual == Float::class.javaObjectType) ||
            (target == Boolean::class.javaPrimitiveType && actual == Boolean::class.javaObjectType)
    }

    private fun defaultFor(type: Class<*>): Any? = when (type) {
        String::class.java -> ""
        Int::class.javaPrimitiveType, Int::class.javaObjectType -> 0
        Float::class.javaPrimitiveType, Float::class.javaObjectType -> 0f
        Double::class.javaPrimitiveType, Double::class.javaObjectType -> 0.0
        Boolean::class.javaPrimitiveType, Boolean::class.javaObjectType -> false
        else -> null
    }

    private fun checkSherpaClassAvailable(): Boolean = isSherpaClassPresent()

    companion object {
        const val SAMPLE_RATE = 16_000
        const val FEATURE_DIM = 80
        const val TRIGGER_COOLDOWN_MS = 2_000L

        internal fun isSherpaClassPresent(): Boolean = runCatching {
            Class.forName(
                "com.k2fsa.sherpa.onnx.KeywordSpotter",
                false,
                SherpaWakeWordEngine::class.java.classLoader
            )
            true
        }.getOrDefault(false)
    }
}
