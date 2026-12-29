package io.github.january.appium.session

import io.appium.java_client.AppiumDriver
import io.github.january.appium.config.AppLanguage
import io.github.january.appium.device.data.Device

data class MobileSession(
    val device: Device,
    val driver: AppiumDriver,
    // Language the app was started in: the test's AppLanguage or the run-wide one.
    val appLanguage: AppLanguage,
    // Arguments of the current @ParameterizedTest invocation, then those of
    // the @ParameterizedClass around it. Empty for regular tests.
    // Lets pages and helpers read test data without passing it around.
    val testParameters: List<Any?> = emptyList()
)
