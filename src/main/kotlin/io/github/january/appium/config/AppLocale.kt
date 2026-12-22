package io.github.january.appium.config

/**
 * App language for one test, overriding the run-wide
 * [FrameworkConfig.language] / [FrameworkConfig.locale].
 *
 * Pass it as an argument of a parameterized test and the session
 * starts with the app in that language:
 *
 * ```
 * @ParameterizedTest
 * @MethodSource("locales")
 * fun titleIsTranslated(appLocale: AppLocale, expectedTitle: String) { ... }
 *
 * companion object {
 *     @JvmStatic
 *     fun locales() = listOf(
 *         Arguments.of(AppLocale("en", "US"), "Settings"),
 *         Arguments.of(AppLocale("ru", "RU"), "Настройки")
 *     )
 * }
 * ```
 */
data class AppLocale(
    val language: String,
    val locale: String
) {
    init {
        require(language.isNotBlank()) {
            "Language must not be blank"
        }

        require(locale.isNotBlank()) {
            "Locale must not be blank"
        }
    }
}
