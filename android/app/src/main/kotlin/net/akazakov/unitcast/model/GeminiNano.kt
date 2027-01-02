package net.akazakov.unitcast.model

import android.content.Context
import android.util.Log
import com.google.mlkit.common.MlKit
import com.google.mlkit.genai.common.FeatureStatus
import com.google.mlkit.genai.common.GenAiException
import com.google.mlkit.genai.common.GenAiException.ErrorCode
import com.google.mlkit.genai.prompt.Feature
import com.google.mlkit.genai.prompt.GenerateContentRequest
import com.google.mlkit.genai.prompt.Generation
import com.google.mlkit.genai.prompt.SystemInstruction
import com.google.mlkit.genai.prompt.TextPart
import com.google.mlkit.genai.prompt.generateContentRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.withContext
import net.akazakov.unitcast.model.LocalModel.Reply
import net.akazakov.unitcast.model.LocalModel.Status

/** A formula is short. */
private const val MOST_TOKENS = 48

/**
 * The model that Android has on some phones, behind the system service AICore. The library talks to the service only
 * after the first call, so a phone without it pays nothing, and no part of a phrase leaves the phone.
 */
class GeminiNano(context: Context) : LocalModel {
    // The app leaves out the provider that would do this at every start. It may be done only once, even if the client
    // cannot be created: a second call fails for that reason alone and hides the first error.
    private val library by lazy { MlKit.initialize(context) }
    private val client by lazy {
        library
        Generation.getClient()
    }

    override suspend fun status(): Status = guarded(::failureOf) {
        when (client.checkStatus()) {
            FeatureStatus.AVAILABLE -> Status.Available
            FeatureStatus.DOWNLOADABLE -> Status.Downloadable
            FeatureStatus.DOWNLOADING -> Status.Downloading
            else -> Status.Unavailable
        }
    }

    override suspend fun answer(instruction: String, phrase: String): Reply = guarded(::refusalOf) {
        val response = client.generateContent(requestFor(instruction, phrase))
        Reply.Text(response.candidates.firstOrNull()?.text.orEmpty())
    }

    override suspend fun download() = guarded({}) { client.download().collect() }

    private suspend fun requestFor(instruction: String, phrase: String): GenerateContentRequest {
        // Models on older phones take no instruction separate from the text.
        val isApart = Feature.SYSTEM_PROMPT in client.getAvailableFeatures()
        val text = if (isApart) phrase else listOf(instruction, "Phrase: $phrase", "Answer:").joinToString("\n")
        return generateContentRequest(TextPart(text)) {
            if (isApart) systemInstruction = SystemInstruction(instruction)
            // Always the most probable token.
            temperature = 0f
            topK = 1
            seed = 1
            candidateCount = 1
            maxOutputTokens = MOST_TOKENS
        }
    }
}

/** The library may fail in any way on a phone that it does not know. The app has to go on. */
@Suppress("TooGenericExceptionCaught")
private suspend fun <T> guarded(onError: (Throwable) -> T, run: suspend () -> T): T = withContext(Dispatchers.Default) {
    try {
        run()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: Exception) {
        onError(error)
    } catch (error: LinkageError) {
        onError(error)
    }
}

/** A phone without the model reports a status too, so an error is not evidence about the phone. */
private fun failureOf(error: Throwable): Status {
    // The question contained no phrase, so all of it can be logged.
    Log.w("Unitcast", "The model has no status", error)
    return Status.Failed(causeOf(error))
}

private fun refusalOf(error: Throwable): Reply {
    val reason = when ((error as? GenAiException)?.errorCode) {
        ErrorCode.BUSY -> Refusal.Busy
        ErrorCode.PER_APP_BATTERY_USE_QUOTA_EXCEEDED -> Refusal.Quota
        ErrorCode.BACKGROUND_USE_BLOCKED -> Refusal.Background
        else -> Refusal.Failed
    }
    return Reply.None(reason, causeOf(error))
}

/** A starting point for finding the cause: the error code of the library, or the class of the first error. */
private fun causeOf(error: Throwable): String {
    val errors = generateSequence(error) { it.cause }.toList()
    val coded = errors.filterIsInstance<GenAiException>().firstOrNull()
    return if (coded != null) "GenAiException ${coded.errorCode}" else errors.last().javaClass.name
}
