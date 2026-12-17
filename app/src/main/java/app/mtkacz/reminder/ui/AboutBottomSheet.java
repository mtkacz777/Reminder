package app.mtkacz.reminder.ui;

import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialogFragment;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.util.List;

import app.mtkacz.reminder.BuildConfig;
import app.mtkacz.reminder.R;
import app.mtkacz.reminder.util.PreferencesManager;

/**
 * {@link BottomSheetDialogFragment} launched from the navigation drawer displaying application
 * license / third-party open-source library notices and three separate build version attributes
 * (version name, build timestamp, and Git commit hash).
 */
public class AboutBottomSheet extends BottomSheetDialogFragment {

    private static final String FALLBACK_VALUE = "unknown";

    @NonNull
    public static AboutBottomSheet newInstance() {
        return new AboutBottomSheet();
    }

    @VisibleForTesting
    record VersionDetails(
            @NonNull String versionName,
            @NonNull String buildTime,
            @NonNull String gitHash
    ) {
        @NonNull
        List<String> asLines() {
            return List.of(versionName, buildTime, gitHash);
        }
    }

    @VisibleForTesting
    @NonNull
    static String sanitizeValue(@Nullable String rawValue) {
        if (rawValue == null) {
            return FALLBACK_VALUE;
        }
        String trimmed = rawValue.trim();
        return trimmed.isEmpty() ? FALLBACK_VALUE : trimmed;
    }

    @VisibleForTesting
    @NonNull
    static VersionDetails buildVersionDetails(
            @NonNull String versionNameTemplate,
            @NonNull String buildTimeTemplate,
            @NonNull String gitHashTemplate,
            @Nullable String rawVersionName,
            @Nullable String rawBuildTime,
            @Nullable String rawGitHash
    ) {
        return new VersionDetails(
                String.format(versionNameTemplate, sanitizeValue(rawVersionName)),
                String.format(buildTimeTemplate, sanitizeValue(rawBuildTime)),
                String.format(gitHashTemplate, sanitizeValue(rawGitHash))
        );
    }

    @Override
    public int getTheme() {
        return R.style.Theme_Reminder_BottomSheetDialog;
    }

    @Override
    public void onStart() {
        super.onStart();
        if (getDialog() != null && getDialog().getWindow() != null) {
            getDialog().getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            View sheet = getDialog().findViewById(com.google.android.material.R.id.design_bottom_sheet);
            if (sheet != null) {
                sheet.setBackgroundColor(Color.TRANSPARENT);
                BottomSheetBehavior<View> behavior = BottomSheetBehavior.from(sheet);
                behavior.setSkipCollapsed(true);
                behavior.setState(BottomSheetBehavior.STATE_EXPANDED);
            }
        }
    }

    @Nullable
    @Override
    public View onCreateView(
            @NonNull LayoutInflater inflater,
            @Nullable ViewGroup container,
            @Nullable Bundle savedInstanceState
    ) {
        return inflater.inflate(R.layout.bottom_sheet_about, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        int themeColor = new PreferencesManager(requireContext()).getAppTextColor(Color.GRAY);
        ImageView iconLicenses = view.findViewById(R.id.icon_open_source_licenses);
        if (iconLicenses != null) {
            iconLicenses.setImageTintList(ColorStateList.valueOf(themeColor));
        }

        VersionDetails details = buildVersionDetails(
                getString(R.string.about_version_name_format),
                getString(R.string.about_build_time_format),
                getString(R.string.about_git_hash_format),
                BuildConfig.VERSION_NAME,
                BuildConfig.BUILD_TIME,
                BuildConfig.GIT_HASH
        );

        TextView textVersionName = view.findViewById(R.id.text_about_version_name);
        TextView textBuildTime = view.findViewById(R.id.text_about_build_time);
        TextView textGitHash = view.findViewById(R.id.text_about_git_hash);

        textVersionName.setText(details.versionName());
        textBuildTime.setText(details.buildTime());
        textGitHash.setText(details.gitHash());

        view.findViewById(R.id.layout_open_source_licenses)
                .setOnClickListener(v -> showOpenSourceLicensesDialog());
        view.findViewById(R.id.btn_close).setOnClickListener(v -> dismiss());
    }

    private void showOpenSourceLicensesDialog() {
        if (!isAdded()) {
            return;
        }
        new MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.licenses_dialog_title)
                .setMessage(R.string.licenses_dialog_content)
                .setPositiveButton(R.string.licenses_dialog_close, null)
                .show();
    }
}
