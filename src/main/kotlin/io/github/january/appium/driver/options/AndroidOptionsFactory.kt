package io.github.january.appium.driver.options

import io.appium.java_client.android.options.UiAutomator2Options
import io.github.january.appium.config.AppLocale
import io.github.january.appium.device.data.Device
import java.io.File
import java.time.Duration

class AndroidOptionsFactory(
    appPath: String,
    private val language: String,
    private val locale: String,
    private val ocrEnabled: Boolean = false
) {

    private val appFile = File(appPath).absoluteFile

    init {
        require(appPath.isNotBlank()) {
            "Android application path must not be blank"
        }

        require(appFile.isFile) {
            "Android application was not found: ${appFile.path}"
        }

        require(language.isNotBlank()) {
            "Android language must not be blank"
        }

        require(locale.isNotBlank()) {
            "Android locale must not be blank"
        }
    }

    /**
     * @param appLocale language of this test; null means the run-wide one.
     */
    fun create(
        device: Device,
        appLocale: AppLocale? = null
    ): UiAutomator2Options {
        require(device.isAndroid) {
            "Device '${device.id}' is not an Android device"
        }

        val appPackage = requireNotNull(device.appPackage) {
            "appPackage is required for Android device '${device.id}'"
        }

        val appActivity = requireNotNull(device.appActivity) {
            "appActivity is required for Android device '${device.id}'"
        }

        val systemPort = requireNotNull(device.systemPort) {
            "systemPort is required for Android device '${device.id}'"
        }

        val chromedriverPort = requireNotNull(device.chromedriverPort) {
            "chromedriverPort is required for Android device '${device.id}'"
        }

        val sessionLanguage = appLocale?.language ?: language
        val sessionLocale = appLocale?.locale ?: locale

        return UiAutomator2Options()
            .setPlatformName(device.platformName)
            .setPlatformVersion(device.platformVersion)
            .setDeviceName(device.deviceName)
            .setUdid(device.udid)
            .setAutomationName(device.automationName)

            // Application: wait until the launch activity is really shown.
            .setApp(appFile.path)
            .setAppPackage(appPackage)
            .setAppActivity(appActivity)
            .setAppWaitPackage(appPackage)
            .setAppWaitActivity(appActivity)
            .setAppWaitForLaunch(true)
            .setAppWaitDuration(APP_WAIT_TIMEOUT)

            .setLanguage(sessionLanguage)
            .setLocale(sessionLocale)

            // Lifecycle: every test starts from a freshly installed app,
            // no state leaks between tests.
            .setFullReset(true)
            .setNoReset(false)
            .setAutoGrantPermissions(true)
            .setGpsEnabled(true)

            // Device behaviour during the session.
            .setDisableWindowAnimation(true)
            .setIsHeadless(true)
            // Emulators have no lock screen: skip the unlock helper app.
            .setSkipUnlock(true)
            // Android 9+ forbids hidden APIs; ignore the warning on emulators.
            .setIgnoreHiddenApiPolicyError(true)

            // Timeouts: first install of the app and UiAutomator2 server
            // on a cold emulator takes minutes.
            .setAdbExecTimeout(ADB_EXEC_TIMEOUT)
            .setAndroidInstallTimeout(APP_INSTALL_TIMEOUT)
            .setUiautomator2ServerLaunchTimeout(
                UIAUTOMATOR_SERVER_LAUNCH_TIMEOUT
            )
            .setUiautomator2ServerInstallTimeout(
                UIAUTOMATOR_SERVER_INSTALL_TIMEOUT
            )
            .setNewCommandTimeout(NEW_COMMAND_TIMEOUT)

            // Parallel runs: each device needs its own helper ports.
            .setSystemPort(systemPort)
            .setChromedriverPort(chromedriverPort)

            .apply {
                // Hides the on-screen keyboard right after typing,
                // so it never covers the next element.
                setCapability("appium:hideKeyboard", true)

                if (ocrEnabled) {
                    withOcrSettings(sessionLanguage)
                }
            }
    }

    private companion object {
        val APP_WAIT_TIMEOUT: Duration =
            Duration.ofSeconds(60)

        val ADB_EXEC_TIMEOUT: Duration =
            Duration.ofSeconds(180)

        val APP_INSTALL_TIMEOUT: Duration =
            Duration.ofSeconds(300)

        val UIAUTOMATOR_SERVER_LAUNCH_TIMEOUT: Duration =
            Duration.ofSeconds(120)

        val UIAUTOMATOR_SERVER_INSTALL_TIMEOUT: Duration =
            Duration.ofSeconds(120)

        val NEW_COMMAND_TIMEOUT: Duration =
            Duration.ofMinutes(30)
    }
}
