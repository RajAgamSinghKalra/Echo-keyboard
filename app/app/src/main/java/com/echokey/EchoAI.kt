package com.echokey

import android.app.Application
import android.util.Log
import com.runanywhere.sdk.core.types.InferenceFramework
import com.runanywhere.sdk.core.onnx.ONNX
import com.runanywhere.sdk.llm.llamacpp.LlamaCPP
import com.runanywhere.sdk.public.RunAnywhere
import com.runanywhere.sdk.public.extensions.LLM.LLMGenerationOptions
import com.runanywhere.sdk.public.extensions.Models.ArchiveStructure
import com.runanywhere.sdk.public.extensions.Models.ArchiveType
import com.runanywhere.sdk.public.extensions.Models.ModelArtifactType
import com.runanywhere.sdk.public.extensions.Models.ModelCategory
import com.runanywhere.sdk.public.extensions.downloadModel
import com.runanywhere.sdk.public.extensions.generate
import com.runanywhere.sdk.public.extensions.isModelDownloaded
import com.runanywhere.sdk.public.extensions.loadLLMModel
import com.runanywhere.sdk.public.extensions.loadSTTModel
import com.runanywhere.sdk.public.extensions.registerModel
import com.runanywhere.sdk.public.extensions.transcribe
import com.runanywhere.sdk.public.extensions.unloadLLMModel
import com.runanywhere.sdk.storage.AndroidPlatformContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.atomic.AtomicBoolean

/**
 * The production on-device inference layer. Model files live in the app's
 * private storage and all inference is performed by the RunAnywhere Android
 * SDK; no desktop service or USB connection is involved.
 */
object EchoAI {
    private const val TAG = "EchoKey"

    data class TextModel(
        val id: String,
        val label: String,
        val url: String,
        val memoryBytes: Long,
    )

    private val textModels = listOf(
        TextModel(
            id = "qwen2.5-0.5b-instruct-q6_k",
            label = "Qwen 2.5 0.5B · faster / low memory",
            url = "https://huggingface.co/Qwen/Qwen2.5-0.5B-Instruct-GGUF/resolve/main/qwen2.5-0.5b-instruct-q6_k.gguf",
            memoryBytes = 600_000_000L,
        ),
        TextModel(
            id = "qwen2.5-1.5b-instruct-q4_k_m",
            label = "Qwen 2.5 1.5B · better replies",
            url = "https://huggingface.co/Qwen/Qwen2.5-1.5B-Instruct-GGUF/resolve/main/qwen2.5-1.5b-instruct-q4_k_m.gguf",
            memoryBytes = 2_500_000_000L,
        ),
    )

    private const val STT_ID = "sherpa-onnx-whisper-tiny.en"
    private const val STT_URL =
        "https://github.com/RunanywhereAI/sherpa-onnx/releases/download/runanywhere-models-v1/sherpa-onnx-whisper-tiny.en.tar.gz"

    interface ReadyCb {
        fun progress(pct: Int, stage: String)
        fun ready()
        fun failed(err: String)
    }

    interface TextCb {
        fun result(text: String)
        fun failed(err: String)
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val prepareMutex = Mutex()
    private val initMutex = Mutex()
    private val generating = AtomicBoolean(false)

    @Volatile private var app: Application? = null
    @Volatile private var initError: String? = null
    @Volatile private var loadedTextId: String? = null
    @Volatile private var speechReady = false
    @Volatile private var status = "Starting local AI…"

    fun initialize(application: Application) {
        if (app != null) return
        app = application
        scope.launch {
            try {
                initializeSdk(application)
            } catch (error: Throwable) {
                Log.e(TAG, "RunAnywhere initialization failed", error)
            }
        }
    }

    @JvmStatic fun isTextReady(): Boolean = loadedTextId != null
    @JvmStatic fun isSpeechReady(): Boolean = speechReady
    @JvmStatic fun statusText(): String = initError?.let { "Local AI error: $it" } ?: status
    @JvmStatic fun modelIds(): Array<String> = textModels.map { it.id }.toTypedArray()
    @JvmStatic fun modelLabels(): Array<String> = textModels.map { it.label }.toTypedArray()
    @JvmStatic fun modelLabel(id: String?): String =
        textModels.firstOrNull { it.id == id }?.label ?: textModels.first().label

    @JvmStatic
    fun prepare(cb: ReadyCb) {
        scope.launch {
            try {
                prepareMutex.withLock {
                    val application = requireNotNull(app)
                    initializeSdk(application)
                    val selected = selectedModel(application)
                    prepareText(selected, cb)
                    prepareSpeech(cb)
                    status = "Local AI ready"
                }
                cb.ready()
            } catch (error: Throwable) {
                val message = error.message ?: error.javaClass.simpleName
                status = "Setup failed"
                Log.e(TAG, "Local AI preparation failed", error)
                cb.failed(message)
            }
        }
    }

    @JvmStatic
    fun selectTextModel(id: String) {
        val application = app ?: return
        if (textModels.none { it.id == id }) return
        Prefs.setTextModelId(application, id)
        if (loadedTextId != id) {
            status = "Model selected · tap Prepare local AI"
        }
    }

    @JvmStatic
    fun draftReply(transcript: String, persona: String, cb: TextCb) {
        if (loadedTextId == null) {
            cb.failed("Open EchoKey and tap Prepare local AI first")
            return
        }
        if (!generating.compareAndSet(false, true)) {
            cb.failed("Local AI is busy")
            return
        }
        scope.launch {
            try {
                val style = persona.takeIf { it.isNotBlank() }?.let { "\nOwner writing style: $it" }.orEmpty()
                val prompt =
                    "The following conversation was read from an Android chat screen. Some UI text, duplicate lines, " +
                        "or incorrect Me/Them labels may be present. Infer the actual conversation, with the newest " +
                        "message at the bottom. Write only the single best next message for the phone owner to send. " +
                        "Match the language, tone, slang, and formality. No quotes or explanation.$style" +
                        "\n\nConversation:\n$transcript\n\nReply:"
                val output = RunAnywhere.generate(
                    prompt = prompt,
                    options = LLMGenerationOptions(
                        maxTokens = 160,
                        temperature = 0.7f,
                        topP = 0.9f,
                    ),
                )
                cb.result(clean(output.text))
            } catch (error: Throwable) {
                Log.e(TAG, "Reply generation failed", error)
                cb.failed(error.message ?: error.javaClass.simpleName)
            } finally {
                generating.set(false)
            }
        }
    }

    @JvmStatic
    fun transcribe(pcm16: ByteArray, cb: TextCb) {
        if (!speechReady) {
            cb.failed("Open EchoKey and tap Prepare local AI first")
            return
        }
        scope.launch {
            try {
                cb.result(RunAnywhere.transcribe(pcm16).trim())
            } catch (error: Throwable) {
                Log.e(TAG, "On-device transcription failed", error)
                cb.failed(error.message ?: error.javaClass.simpleName)
            }
        }
    }

    private suspend fun prepareText(model: TextModel, cb: ReadyCb) {
        if (loadedTextId == model.id) return
        status = "Preparing ${model.label}"
        cb.progress(0, "Registering reply model…")
        RunAnywhere.registerModel(
            id = model.id,
            name = model.label,
            url = model.url,
            framework = InferenceFramework.LLAMA_CPP,
            modality = ModelCategory.LANGUAGE,
            memoryRequirement = model.memoryBytes,
        )
        if (!RunAnywhere.isModelDownloaded(model.id)) {
            RunAnywhere.downloadModel(model.id).collect { progress ->
                val fraction = progress.progress
                val pct = (fraction * 75).toInt().coerceIn(0, 75)
                status = "Downloading reply model · $pct%"
                cb.progress(pct, status)
            }
        }
        if (loadedTextId != null && loadedTextId != model.id) {
            RunAnywhere.unloadLLMModel()
        }
        cb.progress(76, "Loading reply model…")
        RunAnywhere.loadLLMModel(model.id)
        loadedTextId = model.id
    }

    private suspend fun prepareSpeech(cb: ReadyCb) {
        if (speechReady) return
        status = "Preparing offline voice model"
        cb.progress(78, "Registering voice model…")
        RunAnywhere.registerModel(
            id = STT_ID,
            name = "Sherpa Whisper Tiny English",
            url = STT_URL,
            framework = InferenceFramework.ONNX,
            modality = ModelCategory.SPEECH_RECOGNITION,
            artifactType = ModelArtifactType.Archive(
                archiveType = ArchiveType.TAR_GZ,
                structure = ArchiveStructure.NESTED_DIRECTORY,
            ),
            memoryRequirement = 75_000_000L,
        )
        if (!RunAnywhere.isModelDownloaded(STT_ID)) {
            RunAnywhere.downloadModel(STT_ID).collect { progress ->
                val fraction = progress.progress
                val pct = 78 + (fraction * 20).toInt().coerceIn(0, 20)
                status = "Downloading voice model · $pct%"
                cb.progress(pct, status)
            }
        }
        cb.progress(99, "Loading voice model…")
        RunAnywhere.loadSTTModel(STT_ID)
        speechReady = true
        cb.progress(100, "Local AI ready")
    }

    private suspend fun initializeSdk(application: Application) {
        initMutex.withLock {
            if (RunAnywhere.isInitialized) {
                initError = null
                return
            }
            try {
                AndroidPlatformContext.initialize(application)
                LlamaCPP.register()
                ONNX.register()
                RunAnywhere.initializeForDevelopment()
                initError = null
                status = "Local AI needs setup"
                Log.i(TAG, "RunAnywhere initialized on device")
            } catch (error: Throwable) {
                initError = error.message ?: error.javaClass.simpleName
                status = "Local AI unavailable"
                throw error
            }
        }
    }

    private fun selectedModel(application: Application): TextModel {
        val saved = Prefs.textModelId(application)
        return textModels.firstOrNull { it.id == saved } ?: textModels.first()
    }

    private fun clean(value: String?): String {
        var text = value.orEmpty()
            .replace(Regex("(?s)<think>.*?</think>"), "")
            .trim()
        if (text.length >= 2 && text.first() == '"' && text.last() == '"') {
            text = text.substring(1, text.length - 1).trim()
        }
        for (prefix in listOf("Me:", "Reply:", "My reply:")) {
            if (text.startsWith(prefix, ignoreCase = true)) {
                text = text.substring(prefix.length).trim()
            }
        }
        return text
    }
}
