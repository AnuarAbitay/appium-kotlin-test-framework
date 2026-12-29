package io.github.january.appium.config

import java.util.Properties
import kotlin.time.Duration

object FrameworkConfigLoader {

    private const val CONFIG_FILE = "config.properties"

    /** One setting: its -D name and its name in the environment and in [CONFIG_FILE]. */
    private class Setting(val property: String, val env: String)

    private val APPIUM_JS_PATH = Setting("appium.js.path", "APPIUM_JS_PATH")
    private val ANDROID_APP_PATH = Setting("android.app.path", "ANDROID_APP_PATH")
    private val IOS_SIMULATOR_APP_PATH = Setting("ios.simulator.app.path", "IOS_SIMULATOR_APP_PATH")
    private val IOS_REAL_DEVICE_APP_PATH = Setting("ios.real.device.app.path", "IOS_REAL_DEVICE_APP_PATH")
    private val LANGUAGE = Setting("framework.language", "FRAMEWORK_LANGUAGE")
    private val DEVICE_WAIT_TIMEOUT = Setting("framework.device.wait.timeout", "DEVICE_WAIT_TIMEOUT")
    private val EMULATOR_HEADLESS = Setting("framework.emulator.headless", "EMULATOR_HEADLESS")

    private val fileProperties: Properties by lazy {
        loadProperties()
    }

    fun load(): FrameworkConfig {
        return FrameworkConfig(
            appiumJsPath = requireValue(APPIUM_JS_PATH),
            androidAppPath = getValue(ANDROID_APP_PATH),
            iosSimulatorAppPath = getValue(IOS_SIMULATOR_APP_PATH),
            iosRealDeviceAppPath = getValue(IOS_REAL_DEVICE_APP_PATH),
            language = getLanguage(LANGUAGE),
            emulatorHeadless = getFlag(EMULATOR_HEADLESS, default = true),
            deviceWaitTimeout = getDuration(DEVICE_WAIT_TIMEOUT)
                ?: FrameworkConfig.DEFAULT_DEVICE_WAIT_TIMEOUT
        )
    }

    private fun requireValue(setting: Setting): String {
        return requireNotNull(getValue(setting)) {
            "Required configuration is missing. " +
                    "Set system property '${setting.property}', " +
                    "environment variable '${setting.env}', " +
                    "or property '${setting.env}' in $CONFIG_FILE"
        }
    }

    private fun getFlag(setting: Setting, default: Boolean): Boolean {
        val value = getValue(setting) ?: return default

        return requireNotNull(value.lowercase().toBooleanStrictOrNull()) {
            "Flag must be true or false, but was '$value'. ${whereToCheck(setting)}"
        }
    }

    /** Accepts the enum name in any case: `EN`, `en`. */
    private fun getLanguage(setting: Setting): AppLanguage {
        val value = getValue(setting) ?: return AppLanguage.DEFAULT

        return requireNotNull(
            AppLanguage.entries.find { it.name.equals(value, ignoreCase = true) }
        ) {
            "Language must be one of ${AppLanguage.entries.joinToString()}, " +
                    "but was '$value'. ${whereToCheck(setting)}"
        }
    }

    /** Accepts Kotlin duration text: `15m`, `1h 30m`, `90s`. */
    private fun getDuration(setting: Setting): Duration? {
        val value = getValue(setting) ?: return null

        return requireNotNull(Duration.parseOrNull(value)) {
            "Duration must look like 15m, 1h 30m or 90s, but was '$value'. ${whereToCheck(setting)}"
        }
    }

    /** Names every place a wrong value could have come from. */
    private fun whereToCheck(setting: Setting): String {
        return "Check system property '${setting.property}', " +
                "environment variable '${setting.env}' " +
                "and property '${setting.env}' in $CONFIG_FILE"
    }

    private fun getValue(setting: Setting): String? {
        return System.getProperty(setting.property).normalized()
            ?: System.getenv(setting.env).normalized()
            ?: fileProperties.getProperty(setting.env).normalized()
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
}
