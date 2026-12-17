package app.mtkacz.reminder;

import android.app.Application;

import com.google.android.material.color.DynamicColors;
import com.google.android.material.color.DynamicColorsOptions;

import app.mtkacz.reminder.util.PreferencesManager;
import app.mtkacz.reminder.util.ThemeHelper;

/**
 * Application entry point initializing the persisted theme mode ({@link ThemeHelper})
 * and conditional Material 3 Dynamic Colors based on {@link PreferencesManager#isDynamicColorEnabled()}.
 */
public class ReminderApplication extends Application {

    @Override
    public void onCreate() {
        super.onCreate();
        PreferencesManager prefs = new PreferencesManager(this);
        if (prefs.hasThemeMode()) {
            ThemeHelper.applyThemeMode(this, prefs.getThemeMode());
        }
        DynamicColorsOptions options = new DynamicColorsOptions.Builder()
                .setPrecondition((activity, theme) ->
                        new PreferencesManager(activity).isDynamicColorEnabled())
                .build();
        DynamicColors.applyToActivitiesIfAvailable(this, options);
    }
}
