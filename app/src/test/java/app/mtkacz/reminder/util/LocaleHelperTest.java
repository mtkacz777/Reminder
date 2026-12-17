package app.mtkacz.reminder.util;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

class LocaleHelperTest {

    @ParameterizedTest
    @CsvSource({
            "de, de",
            "DE, de",
            "en, en",
            "EN, en",
            "es, es",
            "ES, es",
            "fr, fr",
            "FR, fr",
            "pl, pl",
            "PL, pl"
    })
    void normalizeSupportedLanguageReturnsCanonicalTagForSupportedLanguages(String input, String expected) {
        assertEquals(expected, LocaleHelper.normalizeSupportedLanguage(input));
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"it", "uk", "ja", "de-DE", "pl-PL"})
    void normalizeSupportedLanguageFallsBackToEnglishForUnsupportedOrBlankInput(String input) {
        assertEquals(LocaleHelper.LANG_ENGLISH, LocaleHelper.normalizeSupportedLanguage(input));
    }
}
