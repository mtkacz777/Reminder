package app.mtkacz.reminder.util;

import android.content.Context;
import android.os.LocaleList;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;
import androidx.appcompat.app.AppCompatDelegate;
import androidx.core.os.LocaleListCompat;

import java.util.Locale;

import app.mtkacz.reminder.R;

/**
 * Helper managing per-app language selection via {@link AppCompatDelegate#setApplicationLocales(LocaleListCompat)}
 * across supported application locales (system default, German, English, Spanish, French, Polish).
 */
public final class LocaleHelper {

    public static final String LANG_SYSTEM = "";
    public static final String LANG_GERMAN = "de";
    public static final String LANG_ENGLISH = "en";
    public static final String LANG_SPANISH = "es";
    public static final String LANG_FRENCH = "fr";
    public static final String LANG_POLISH = "pl";

    private LocaleHelper() {
    }

    @NonNull
    public static String getSelectedLanguageTag() {
        LocaleListCompat appLocales = AppCompatDelegate.getApplicationLocales();
        if (appLocales.isEmpty()) {
            return LANG_SYSTEM;
        }
        Locale first = appLocales.get(0);
        if (first == null) {
            return LANG_SYSTEM;
        }
        return normalizeSupportedLanguage(first.getLanguage());
    }

    public static void setAppLanguage(@Nullable String languageTag) {
        LocaleListCompat targetLocales;
        if (languageTag == null || languageTag.isEmpty()) {
            targetLocales = LocaleListCompat.getEmptyLocaleList();
        } else {
            targetLocales = LocaleListCompat.forLanguageTags(languageTag);
        }
        AppCompatDelegate.setApplicationLocales(targetLocales);
    }

    @NonNull
    public static String getEffectiveLanguageTag(@NonNull Context context) {
        LocaleListCompat appLocales = AppCompatDelegate.getApplicationLocales();
        Locale active = !appLocales.isEmpty() ? appLocales.get(0) : null;
        if (active == null) {
            LocaleList configLocales = context.getResources().getConfiguration().getLocales();
            active = !configLocales.isEmpty() ? configLocales.get(0) : Locale.getDefault();
        }
        return normalizeSupportedLanguage(active != null ? active.getLanguage() : null);
    }

    @NonNull
    public static String getCurrentLanguageDisplayLabel(@NonNull Context context) {
        String selected = getSelectedLanguageTag();
        if (!LANG_SYSTEM.equals(selected)) {
            return getLanguageDisplayName(context, selected);
        }
        String effective = getEffectiveLanguageTag(context);
        String resolvedName = getLanguageDisplayName(context, effective);
        return context.getString(R.string.language_system_default_format, resolvedName);
    }

    @NonNull
    private static String getLanguageDisplayName(@NonNull Context context, @NonNull String languageTag) {
        return switch (languageTag) {
            case LANG_GERMAN -> context.getString(R.string.language_german);
            case LANG_SPANISH -> context.getString(R.string.language_spanish);
            case LANG_FRENCH -> context.getString(R.string.language_french);
            case LANG_POLISH -> context.getString(R.string.language_polish);
            default -> context.getString(R.string.language_english);
        };
    }

    @VisibleForTesting
    @NonNull
    static String normalizeSupportedLanguage(@Nullable String language) {
        if (language == null) {
            return LANG_ENGLISH;
        }
        if (LANG_GERMAN.equalsIgnoreCase(language)) {
            return LANG_GERMAN;
        }
        if (LANG_SPANISH.equalsIgnoreCase(language)) {
            return LANG_SPANISH;
        }
        if (LANG_FRENCH.equalsIgnoreCase(language)) {
            return LANG_FRENCH;
        }
        if (LANG_POLISH.equalsIgnoreCase(language)) {
            return LANG_POLISH;
        }
        return LANG_ENGLISH;
    }
}
