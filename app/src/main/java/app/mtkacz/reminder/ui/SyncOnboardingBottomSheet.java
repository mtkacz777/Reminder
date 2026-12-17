package app.mtkacz.reminder.ui;

import android.content.DialogInterface;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialogFragment;
import com.google.android.material.button.MaterialButton;

import app.mtkacz.reminder.R;
import app.mtkacz.reminder.util.PreferencesManager;

/**
 * Non-blocking first-launch {@link BottomSheetDialogFragment} letting the user choose between
 * connecting a Google account for Google Drive synchronization ({@code GOOGLE_DRIVE} mode) or
 * keeping all tasks strictly offline on the device ({@code LOCAL_ONLY} mode).
 */
public class SyncOnboardingBottomSheet extends BottomSheetDialogFragment {

    public static final String RESULT_CHOICE = "result_choice";
    public static final String CHOICE_CONNECT_GOOGLE = "connect_google";
    public static final String CHOICE_LOCAL_ONLY = "local_only";

    private static final String ARG_REQUEST_KEY = "arg_request_key";
    private static final String STATE_CHOICE_HANDLED = "state_choice_handled";

    private boolean choiceHandled = false;

    @NonNull
    public static SyncOnboardingBottomSheet newInstance(@NonNull String requestKey) {
        SyncOnboardingBottomSheet sheet = new SyncOnboardingBottomSheet();
        Bundle args = new Bundle();
        args.putString(ARG_REQUEST_KEY, requestKey);
        sheet.setArguments(args);
        return sheet;
    }

    @VisibleForTesting
    static void applyLocalOnlyOnboardingChoice(@NonNull PreferencesManager prefs) {
        prefs.setHasSeenSyncOnboarding(true);
        prefs.setSyncMode(PreferencesManager.SYNC_MODE_LOCAL_ONLY);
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
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.bottom_sheet_sync_onboarding, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        if (savedInstanceState != null) {
            choiceHandled = savedInstanceState.getBoolean(STATE_CHOICE_HANDLED, false);
        }

        PreferencesManager prefs = new PreferencesManager(requireContext());
        int themeColor = prefs.getAppTextColor(Color.GRAY);
        int onThemeColor = PreferencesManager.getContrastColor(themeColor);
        ColorStateList themeTint = ColorStateList.valueOf(themeColor);

        ImageView icon = view.findViewById(R.id.icon_sync_onboarding);
        MaterialButton btnConnect = view.findViewById(R.id.btn_connect_google);
        MaterialButton btnLocal = view.findViewById(R.id.btn_use_without_login);

        if (icon != null) {
            icon.setImageTintList(themeTint);
        }
        btnConnect.setBackgroundTintList(themeTint);
        btnConnect.setTextColor(onThemeColor);
        btnLocal.setTextColor(themeColor);

        btnConnect.setOnClickListener(v -> {
            if (choiceHandled) return;
            choiceHandled = true;
            postChoiceResult(CHOICE_CONNECT_GOOGLE);
            dismiss();
        });

        btnLocal.setOnClickListener(v -> {
            selectLocalOnly();
            dismiss();
        });

        view.findViewById(R.id.btn_close).setOnClickListener(v -> {
            selectLocalOnly();
            dismiss();
        });
    }

    @Override
    public void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putBoolean(STATE_CHOICE_HANDLED, choiceHandled);
    }

    @Override
    public void onCancel(@NonNull DialogInterface dialog) {
        super.onCancel(dialog);
        if (!choiceHandled) {
            selectLocalOnly();
        }
    }

    private void selectLocalOnly() {
        if (choiceHandled) return;
        choiceHandled = true;
        applyLocalOnlyOnboardingChoice(new PreferencesManager(requireContext()));
        postChoiceResult(CHOICE_LOCAL_ONLY);
    }

    private void postChoiceResult(@NonNull String choice) {
        Bundle args = getArguments();
        String requestKey = args != null ? args.getString(ARG_REQUEST_KEY) : null;
        if (requestKey != null && !requestKey.isEmpty()) {
            Bundle result = new Bundle();
            result.putString(RESULT_CHOICE, choice);
            getParentFragmentManager().setFragmentResult(requestKey, result);
        }
    }
}
