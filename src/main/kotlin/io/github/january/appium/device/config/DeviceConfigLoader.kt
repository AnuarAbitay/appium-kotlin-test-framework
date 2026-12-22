package io.github.january.appium.device.config

import com.fasterxml.jackson.core.JacksonException
import com.fasterxml.jackson.databind.DeserializationFeature
import com.fasterxml.jackson.databind.JsonMappingException
import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.databind.exc.UnrecognizedPropertyException
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory
import com.fasterxml.jackson.module.kotlin.KotlinInvalidNullException
import com.fasterxml.jackson.module.kotlin.KotlinModule
import com.fasterxml.jackson.module.kotlin.readValue
import io.github.january.appium.device.data.DeviceConfig
import java.io.IOException

object DeviceConfigLoader {

    private const val DEFAULT_RESOURCE_NAME = "devices.yml"

    private const val REQUIRED_FIELD_MISSING = "required field must be set"

    private val objectMapper = ObjectMapper(YAMLFactory())
        .registerModule(KotlinModule.Builder().build())
        .configure(
            DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES,
            true
        )
        .configure(
            DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES,
            true
        )

    fun load(
        resourceName: String = DEFAULT_RESOURCE_NAME
    ): DeviceConfig {
        require(resourceName.isNotBlank()) {
            "Device configuration resource name must not be blank"
        }

        val normalizedResourceName = resourceName.removePrefix("/")

        val inputStream = DeviceConfigLoader::class.java
            .classLoader
            .getResourceAsStream(normalizedResourceName)
            ?: throw IllegalStateException(
                "Device configuration '$normalizedResourceName' " +
                        "was not found in classpath"
            )

        return try {
            inputStream.use { stream ->
                objectMapper.readValue<DeviceConfig>(stream)
            }
        } catch (exception: JacksonException) {
            throw IllegalArgumentException(
                "Invalid $normalizedResourceName" +
                        "${describeLocation(exception)}: " +
                        describeProblem(exception),
                exception
            )
        } catch (exception: IOException) {
            throw IllegalStateException(
                "Failed to read device configuration " +
                        "'$normalizedResourceName'",
                exception
            )
        }
    }

    /**
     * Where parsing failed, e.g. ` at line 27, devices[1].appActivity`.
     * The path is exact; for a missing field the line points to the end
     * of that device, where Jackson noticed the field was not there.
     */
    private fun describeLocation(exception: JacksonException): String {
        val line = exception.location
            ?.lineNr
            ?.takeIf { it > 0 }
            ?.let { "line $it" }

        val path = (exception as? JsonMappingException)
            ?.path
            ?.joinToString("") { reference ->
                if (reference.index >= 0) "[${reference.index}]" else ".${reference.fieldName}"
            }
            ?.removePrefix(".")
            ?.takeIf(String::isNotEmpty)

        val parts = listOfNotNull(line, path)

        return if (parts.isEmpty()) "" else parts.joinToString(prefix = " at ")
    }

    /** Plain words for the common mistakes instead of Jackson's wording. */
    private fun describeProblem(exception: JacksonException): String {
        return when (exception) {
            is UnrecognizedPropertyException ->
                "unknown field, expected one of " +
                        exception.knownPropertyIds.orEmpty().map(Any::toString).sorted().joinToString()

            is KotlinInvalidNullException ->
                REQUIRED_FIELD_MISSING

            else -> {
                // Boolean and Int fields: Jackson reports them missing with its own type.
                if (exception.originalMessage.startsWith("Missing required creator property")) {
                    REQUIRED_FIELD_MISSING
                } else {
                    exception.originalMessage
                }
            }
        }
    }
}
