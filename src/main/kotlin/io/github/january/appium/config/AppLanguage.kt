package io.github.january.appium.config

/**
 * App language with every code a session needs, so a test names
 * only the language and never writes codes by hand.
 *
 * The run-wide language is [FrameworkConfig.language]. Pass a value as
 * an argument of a parameterized test and the session starts with the
 * app in that language:
 *
 * ```
 * @ParameterizedTest
 * @EnumSource(AppLanguage::class)
 * fun loginScreenOpens(language: AppLanguage) { ... }
 *
 * @ParameterizedTest
 * @MethodSource("titles")
 * fun titleIsTranslated(language: AppLanguage, expectedTitle: String) { ... }
 *
 * companion object {
 *     @JvmStatic
 *     fun titles() = listOf(
 *         Arguments.of(AppLanguage.EN, "Settings"),
 *         Arguments.of(AppLanguage.RU, "Настройки")
 *     )
 * }
 * ```
 *
 * @property language ISO 639 code: Appium `language` on both platforms.
 * @property country ISO 3166 code: Appium `locale` on Android.
 * @property ocrLanguage Tesseract code for the Appium OCR plugin.
 */
enum class AppLanguage(
    val language: String,
    val country: String,
    val ocrLanguage: String
) {
    EN("en", "US", "eng"),
    RU("ru", "RU", "rus"),
    KK("kk", "KZ", "kaz");

    /** Appium `locale` on iOS: XCUITest wants the `en_US` form. */
    val iosLocale: String
        get() = "${language}_$country"

    companion object {
        val DEFAULT = RU
    }
}
