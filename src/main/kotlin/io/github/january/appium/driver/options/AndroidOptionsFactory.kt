package io.github.january.appium.driver.options

import io.appium.java_client.android.options.UiAutomator2Options
import io.github.january.appium.config.AppLanguage
import io.github.january.appium.device.data.AndroidDevice
import java.io.File
import java.time.Duration
import java.util.concurrent.ConcurrentHashMap

class AndroidOptionsFactory(
    appPath: String
) {

    private val appFile = File(appPath).absoluteFile

    /**
     * Devices that already got the current build of the app in this run.
     * Appium skips installing an apk with the same versionCode, so the
     * first session on a device forces the install; later sessions only
     * clear the app data.
     */
    private val devicesWithCurrentBuild: MutableSet<String> =
        ConcurrentHashMap.newKeySet()

    init {
        require(appPath.isNotBlank()) {
            "Android application path must not be blank"
        }

        require(appFile.isFile) {
            "Android application was not found: ${appFile.path}"
        }
    }

    fun create(
        device: AndroidDevice,
        appLanguage: AppLanguage
    ): UiAutomator2Options {
        return UiAutomator2Options()
            .setPlatformVersion(device.platformVersion)
            .setDeviceName(device.deviceName)
            .setUdid(device.udid)

            // Application: wait until it is really shown. Any activity of the app
            // counts: a launch activity that opens the next screen at once is
            // never the one on screen, and waiting for it by name always fails.
            .setApp(appFile.path)
            .setAppPackage(device.appPackage)
            .setAppActivity(device.appActivity)
            .setAppWaitPackage(device.appPackage)
            .setAppWaitActivity(ANY_ACTIVITY)
            .setAppWaitForLaunch(true)
            .setAppWaitDuration(APP_WAIT_TIMEOUT)

            .setLanguage(appLanguage.language)
            .setLocale(appLanguage.country)

            // Lifecycle: every test starts with cleared app data, as after
            // a fresh install, without reinstalling the app each time.
            .setFullReset(false)
            .setNoReset(false)
            .setEnforceAppInstall(device.id !in devicesWithCurrentBuild)
            .setAutoGrantPermissions(true)
            .setGpsEnabled(true)

            // Device behaviour during the session.
            .setDisableWindowAnimation(true)
            // Emulators have no lock screen. A real phone may fall asleep
            // between tests: Appium wakes it and dismisses a swipe lock.
            .setSkipUnlock(device.isEmulator)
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
            .setSystemPort(device.systemPort)
            .setChromedriverPort(device.chromedriverPort)

            .apply {
                // Replaces the on-screen keyboard with an empty one for the
                // whole session, so it never covers elements. Typing still
                // works; keyboard buttons (Done, Search) cannot be tapped.
                setCapability("appium:hideKeyboard", true)
            }
    }

    /** Call after a session started, so later sessions skip the install. */
    fun markAppInstalled(device: AndroidDevice) {
        devicesWithCurrentBuild += device.id
    }

    private companion object {
        const val ANY_ACTIVITY = "*"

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
