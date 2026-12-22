package io.github.january.appium.driver.options

import io.appium.java_client.remote.options.BaseOptions
import io.github.january.appium.config.AppLanguage

/**
 * Session settings of the Appium OCR plugin, applied at session start.
 * The plugin reads screen text with Tesseract in the app language.
 */
internal fun <T : BaseOptions<T>> T.withOcrSettings(language: AppLanguage): T = apply {
    setCapability("appium:settings[ocrLanguage]", language.ocrLanguage)
    // Screenshots instead of the MJPEG stream: slower, but always fresh.
    setCapability("appium:settings[ocrUseMjpeg]", false)
    // The screen changes between steps: never reuse a cached recognition.
    setCapability("appium:settings[ocrDisableCache]", true)
    // Grayscale and contrast before recognition: fewer misread letters.
    setCapability("appium:settings[ocrImagePreprocessing]", true)
    // 0 = best, 2 = lowest screenshot quality; low is enough for text and faster.
    setCapability("appium:screenshotQuality", 2)
}
