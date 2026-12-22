package io.github.january.appium.config

import java.util.Properties
import kotlin.time.Duration

object FrameworkConfigLoader {

    private val fileProperties: Properties by lazy {
        loadProperties()
    }

    fun load(): FrameworkConfig {
        return FrameworkConfig(
            appiumJsPath = requireValue(
                propertyName = APPIUM_JS_PATH_PROPERTY,
                environmentName = APPIUM_JS_PATH_ENV
            ),
            androidAppPath = getValue(
                propertyName = ANDROID_APP_PATH_PROPERTY,
                environmentName = ANDROID_APP_PATH_ENV
            ),
            iosSimulatorAppPath = getValue(
                propertyName = IOS_SIMULATOR_APP_PATH_PROPERTY,
                environmentName = IOS_SIMULATOR_APP_PATH_ENV
            ),
            iosRealDeviceAppPath = getValue(
                propertyName = IOS_REAL_DEVICE_APP_PATH_PROPERTY,
                environmentName = IOS_REAL_DEVICE_APP_PATH_ENV
            ),
            language = getLanguage(
                propertyName = LANGUAGE_PROPERTY,
                environmentName = LANGUAGE_ENV
            ),
            ocrEnabled = getFlag(
                propertyName = OCR_ENABLED_PROPERTY,
                environmentName = OCR_ENABLED_ENV,
                default = false
            ),
            emulatorHeadless = getFlag(
                propertyName = EMULATOR_HEADLESS_PROPERTY,
                environmentName = EMULATOR_HEADLESS_ENV,
                default = true
            ),
            deviceWaitTimeout = getDuration(
                propertyName = DEVICE_WAIT_TIMEOUT_PROPERTY,
                environmentName = DEVICE_WAIT_TIMEOUT_ENV
            ) ?: FrameworkConfig.DEFAULT_DEVICE_WAIT_TIMEOUT
        )
    }

    private fun requireValue(
        propertyName: String,
        environmentName: String
    ): String {
        return requireNotNull(
            getValue(
                propertyName = propertyName,
                environmentName = environmentName
            )
        ) {
            "Required configuration is missing. " +
                    "Set system property '$propertyName', " +
                    "environment variable '$environmentName', " +
                    "or property '$environmentName' in $CONFIG_FILE"
        }
    }

    private fun getFlag(
        propertyName: String,
        environmentName: String,
        default: Boolean
    ): Boolean {
        val value = getValue(
            propertyName = propertyName,
            environmentName = environmentName
        ) ?: return default

        return requireNotNull(value.lowercase().toBooleanStrictOrNull()) {
            "Flag must be true or false, but was '$value'. " +
                    "Check system property '$propertyName', " +
                    "environment variable '$environmentName' " +
                    "and property '$environmentName' in $CONFIG_FILE"
        }
    }

    /** Accepts the enum name in any case: `EN`, `en`. */
    private fun getLanguage(
        propertyName: String,
        environmentName: String
    ): AppLanguage {
        val value = getValue(
            propertyName = propertyName,
            environmentName = environmentName
        ) ?: return AppLanguage.DEFAULT

        return requireNotNull(
            AppLanguage.entries.find { it.name.equals(value, ignoreCase = true) }
        ) {
            "Language must be one of ${AppLanguage.entries.joinToString()}, " +
                    "but was '$value'. " +
                    "Check system property '$propertyName', " +
                    "environment variable '$environmentName' " +
                    "and property '$environmentName' in $CONFIG_FILE"
        }
    }

    /** Accepts Kotlin duration text: `15m`, `1h 30m`, `90s`. */
    private fun getDuration(
        propertyName: String,
        environmentName: String
    ): Duration? {
        val value = getValue(
            propertyName = propertyName,
            environmentName = environmentName
        ) ?: return null

        return requireNotNull(Duration.parseOrNull(value)) {
            "Duration must look like 15m, 1h 30m or 90s, but was '$value'. " +
                    "Check system property '$propertyName', " +
                    "environment variable '$environmentName' " +
                    "and property '$environmentName' in $CONFIG_FILE"
        }
    }

    private fun getValue(
        propertyName: String,
        environmentName: String
    ): String? {
        return System.getProperty(propertyName).normalized()
            ?: System.getenv(environmentName).normalized()
            ?: fileProperties
                .getProperty(environmentName)
                .normalized()
    }

    /**
     * Reads the file as UTF-8. Properties.load(InputStream) assumes
     * ISO-8859-1 and garbles non-ASCII paths such as /Users/Тест.
     */
    private fun loadProperties(): Properties {
        val properties = Properties()

        val inputStream = FrameworkConfigLoader::class.java
            .classLoader
            .getResourceAsStream(CONFIG_FILE)
            ?: return properties

        inputStream.reader(Charsets.UTF_8).use { reader ->
            properties.load(reader)
        }

        return properties
    }

    private fun String?.normalized(): String? {
        return this
            ?.trim()
            ?.takeIf(String::isNotBlank)
    }

    private const val CONFIG_FILE =
        "config.properties"

    private const val APPIUM_JS_PATH_PROPERTY =
        "appium.js.path"

    private const val ANDROID_APP_PATH_PROPERTY =
        "android.app.path"

    private const val IOS_SIMULATOR_APP_PATH_PROPERTY =
        "ios.simulator.app.path"

    private const val IOS_REAL_DEVICE_APP_PATH_PROPERTY =
        "ios.real.device.app.path"

    private const val LANGUAGE_PROPERTY =
        "framework.language"

    private const val APPIUM_JS_PATH_ENV =
        "APPIUM_JS_PATH"

    private const val ANDROID_APP_PATH_ENV =
        "ANDROID_APP_PATH"

    private const val IOS_SIMULATOR_APP_PATH_ENV =
        "IOS_SIMULATOR_APP_PATH"

    private const val IOS_REAL_DEVICE_APP_PATH_ENV =
        "IOS_REAL_DEVICE_APP_PATH"

    private const val LANGUAGE_ENV =
        "FRAMEWORK_LANGUAGE"

    private const val OCR_ENABLED_PROPERTY =
        "framework.ocr.enabled"

    private const val OCR_ENABLED_ENV =
        "OCR_ENABLED"

    private const val DEVICE_WAIT_TIMEOUT_PROPERTY =
        "framework.device.wait.timeout"

    private const val DEVICE_WAIT_TIMEOUT_ENV =
        "DEVICE_WAIT_TIMEOUT"

    private const val EMULATOR_HEADLESS_PROPERTY =
        "framework.emulator.headless"

    private const val EMULATOR_HEADLESS_ENV =
        "EMULATOR_HEADLESS"
}
