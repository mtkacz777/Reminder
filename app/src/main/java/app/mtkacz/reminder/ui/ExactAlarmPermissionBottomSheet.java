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
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.annotation.VisibleForTesting;

import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialogFragment;
import com.google.android.material.button.MaterialButton;

import app.mtkacz.reminder.R;
import app.mtkacz.reminder.util.PreferencesManager;

/**
 * Prompts the user to enable Android's "Alarms & reminders" (exact alarms) permission
 * after a fresh start / data reset or when configuring their first task alert.
 */
public class ExactAlarmPermissionBottomSheet extends BottomSheetDialogFragment {

    public static final String RESULT_ACTION = "result_action";
    public static final String ACTION_OPEN_SETTINGS = "open_settings";
    public static final String ACTION_LATER = "later";

    public static final String REASON_STARTUP = "startup";
    public static final String REASON_FIRST_ALERT = "first_alert";

    private static final String ARG_REQUEST_KEY = "arg_request_key";
    private static final String ARG_REASON = "arg_reason";
    private static final String STATE_ACTION_HANDLED = "state_action_handled";

    private boolean actionHandled = false;

    @NonNull
    public static ExactAlarmPermissionBottomSheet newInstance(
            @NonNull String requestKey,
            @NonNull String reason
    ) {
        ExactAlarmPermissionBottomSheet sheet = new ExactAlarmPermissionBottomSheet();
        Bundle args = new Bundle();
        args.putString(ARG_REQUEST_KEY, requestKey);
        args.putString(ARG_REASON, reason);
        sheet.setArguments(args);
        return sheet;
    }

    @VisibleForTesting
    @StringRes
    static int resolveDescriptionRes(@Nullable String reason) {
        if (REASON_FIRST_ALERT.equals(reason)) {
            return R.string.exact_alarms_prompt_first_alert_description;
        }
        return R.string.exact_alarms_prompt_startup_description;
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
        return inflater.inflate(R.layout.bottom_sheet_exact_alarm_permission, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        if (savedInstanceState != null) {
            actionHandled = savedInstanceState.getBoolean(STATE_ACTION_HANDLED, false);
        }

        PreferencesManager prefs = new PreferencesManager(requireContext());
        int themeColor = prefs.getAppTextColor(Color.GRAY);
        int onThemeColor = PreferencesManager.getContrastColor(themeColor);
        ColorStateList themeTint = ColorStateList.valueOf(themeColor);

        Bundle args = getArguments();
        String reason = args != null ? args.getString(ARG_REASON, REASON_STARTUP) : REASON_STARTUP;

        ImageView icon = view.findViewById(R.id.icon_exact_alarm_prompt);
        TextView description = view.findViewById(R.id.text_exact_alarm_prompt_description);
        MaterialButton btnAllow = view.findViewById(R.id.btn_allow_exact_alarms);
        MaterialButton btnLater = view.findViewById(R.id.btn_exact_alarms_later);

        if (icon != null) {
            icon.setImageTintList(themeTint);
        }
        if (description != null) {
            description.setText(resolveDescriptionRes(reason));
        }
        btnAllow.setBackgroundTintList(themeTint);
        btnAllow.setTextColor(onThemeColor);
        btnLater.setTextColor(themeColor);

        btnAllow.setOnClickListener(v -> {
            if (actionHandled) return;
            actionHandled = true;
            postActionResult(ACTION_OPEN_SETTINGS);
            dismiss();
        });

        btnLater.setOnClickListener(v -> {
            selectLater();
            dismiss();
        });

        view.findViewById(R.id.btn_close).setOnClickListener(v -> {
            selectLater();
            dismiss();
        });
    }

    @Override
    public void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putBoolean(STATE_ACTION_HANDLED, actionHandled);
    }

    @Override
    public void onCancel(@NonNull DialogInterface dialog) {
        super.onCancel(dialog);
        if (!actionHandled) {
            selectLater();
        }
    }

    private void selectLater() {
        if (actionHandled) return;
        actionHandled = true;
        postActionResult(ACTION_LATER);
    }

    private void postActionResult(@NonNull String action) {
        Bundle args = getArguments();
        String requestKey = args != null ? args.getString(ARG_REQUEST_KEY) : null;
        if (requestKey != null && !requestKey.isEmpty()) {
            Bundle result = new Bundle();
            result.putString(RESULT_ACTION, action);
            getParentFragmentManager().setFragmentResult(requestKey, result);
        }
    }
}
