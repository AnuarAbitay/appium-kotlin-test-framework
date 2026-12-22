package io.github.january.appium.driver.options

import io.appium.java_client.remote.options.BaseOptions

/**
 * Session settings of the Appium OCR plugin, applied at session start.
 * The plugin reads screen text with Tesseract, so it needs Tesseract's
 * code of the app language: `ru` -> `rus`.
 */
internal fun <T : BaseOptions<T>> T.withOcrSettings(language: String): T = apply {
    setCapability("appium:settings[ocrLanguage]", tesseractLanguage(language))
    // Screenshots instead of the MJPEG stream: slower, but always fresh.
    setCapability("appium:settings[ocrUseMjpeg]", false)
    // The screen changes between steps: never reuse a cached recognition.
    setCapability("appium:settings[ocrDisableCache]", true)
    // Grayscale and contrast before recognition: fewer misread letters.
    setCapability("appium:settings[ocrImagePreprocessing]", true)
    // 0 = best, 2 = lowest screenshot quality; low is enough for text and faster.
    setCapability("appium:screenshotQuality", 2)
}

// ponytail: short list, add a language when an app needs it
private fun tesseractLanguage(language: String): String {
    return when (language.lowercase()) {
        "ru" -> "rus"
        "kk" -> "kaz"
        "uk" -> "ukr"
        "de" -> "deu"
        "fr" -> "fra"
        "es" -> "spa"
        else -> "eng"
    }
}
