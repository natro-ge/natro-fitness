package app.gymlog.ai

import app.gymlog.data.TrainingData
import com.anthropic.client.okhttp.AnthropicOkHttpClient
import com.anthropic.core.JsonValue
import com.anthropic.errors.AnthropicIoException
import com.anthropic.errors.AnthropicServiceException
import com.anthropic.errors.BadRequestException
import com.anthropic.errors.InternalServerException
import com.anthropic.errors.PermissionDeniedException
import com.anthropic.errors.RateLimitException
import com.anthropic.errors.UnauthorizedException
import com.anthropic.models.beta.messages.BetaJsonOutputFormat
import com.anthropic.models.beta.messages.BetaOutputConfig
import com.anthropic.models.beta.messages.BetaStopReason
import com.anthropic.models.beta.messages.MessageCreateParams
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.time.Duration

class PlanException(message: String) : Exception(message)

/**
 * Asks Claude Opus 5.5 for today's plan. Structured output (a fixed JSON schema) so every plan parses,
 * and server-side refusal fallback ("fallbacks": "default") so a classifier false positive is retried
 * on Anthropic's recommended fallback model instead of failing. Always called off the main thread.
 */
object PlanClient {
    private const val MODEL = "claude-opus-5-5"
    private const val FALLBACK_BETA = "server-side-fallback-2026-07-01"

    /** Call from the main thread: the prompt reads app state there; only the network call moves to IO. */
    suspend fun generate(apiKey: String, split: String, data: TrainingData): DayPlan {
        val input = PlanPrompt.build(split, data)
        return request(apiKey, split, input)
    }

    private suspend fun request(apiKey: String, split: String, input: PlanPrompt.Input): DayPlan = withContext(Dispatchers.IO) {
        val client = AnthropicOkHttpClient.builder()
            .apiKey(apiKey)
            .timeout(Duration.ofMinutes(4))
            .maxRetries(2)
            .build()
        try {
            val params = MessageCreateParams.builder()
                .model(MODEL)
                .maxTokens(16000L)
                .addBeta(FALLBACK_BETA)
                .fallbacksDefault()
                .system(PlanPrompt.SYSTEM)
                .outputConfig(
                    BetaOutputConfig.builder()
                        .effort(BetaOutputConfig.Effort.MEDIUM)
                        .format(BetaJsonOutputFormat.builder().schema(schema()).build())
                        .build()
                )
                .addUserMessage(input.text)
                .build()

            val response = try {
                client.beta().messages().create(params)
            } catch (e: UnauthorizedException) {
                throw PlanException("Claude rejected the API key. Check it in Settings → Claude.")
            } catch (e: PermissionDeniedException) {
                throw PlanException("This API key can't use Claude Opus 5.5.")
            } catch (e: RateLimitException) {
                throw PlanException("Rate limited by the API. Try again in a minute.")
            } catch (e: BadRequestException) {
                throw PlanException("The request was rejected: ${e.message}")
            } catch (e: InternalServerException) {
                throw PlanException("Claude is having trouble right now. Try again shortly.")
            } catch (e: AnthropicServiceException) {
                throw PlanException("API error ${e.statusCode()}: ${e.message}")
            } catch (e: AnthropicIoException) {
                throw PlanException("No connection. The last saved plan still works offline.")
            }

            // Branch on stop_reason before reading content: the whole fallback chain may have declined.
            when (response.stopReason().orElse(null)) {
                BetaStopReason.REFUSAL -> throw PlanException("Claude declined this request. Try Regenerate.")
                BetaStopReason.MAX_TOKENS -> throw PlanException("The plan was cut off. Try Regenerate.")
                else -> {}
            }
            val text = response.content().mapNotNull { it.text().orElse(null)?.text() }.joinToString("")
            val json = try {
                JSONObject(text)
            } catch (e: Exception) {
                throw PlanException("Couldn't read the plan Claude sent.")
            }
            val arr = json.getJSONArray("exercises")
            val exercises = (0 until arr.length()).map { PlannedExercise.fromJson(arr.getJSONObject(it)) }
            if (exercises.isEmpty()) throw PlanException("Claude sent an empty plan. Try Regenerate.")
            DayPlan(split, exercises, json.optString("plan_note"), System.currentTimeMillis(), input.weeks)
        } finally {
            client.close()
        }
    }

    private fun schema(): BetaJsonOutputFormat.Schema {
        val b = BetaJsonOutputFormat.Schema.builder()
        val o = PlanPrompt.schema
        o.keys().forEach { k -> b.putAdditionalProperty(k, JsonValue.from(plain(o.get(k)))) }
        return b.build()
    }

    /** org.json → plain Kotlin maps/lists that the SDK's JsonValue.from understands. */
    private fun plain(v: Any?): Any? = when (v) {
        is JSONObject -> v.keys().asSequence().associateWith { plain(v.get(it)) }
        is JSONArray -> (0 until v.length()).map { plain(v.get(it)) }
        JSONObject.NULL -> null
        else -> v
    }
}
