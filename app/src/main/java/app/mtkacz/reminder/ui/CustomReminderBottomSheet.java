package app.mtkacz.reminder.ui;

import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AutoCompleteTextView;
import android.widget.EditText;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import com.google.android.material.bottomsheet.BottomSheetDialogFragment;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.textfield.TextInputLayout;

import app.mtkacz.reminder.R;
import app.mtkacz.reminder.util.PreferencesManager;

/**
 * {@link BottomSheetDialogFragment} for specifying a custom early-reminder offset (numeric interval
 * and unit: minutes, hours, days, or weeks before the task occurrence).
 */
public class CustomReminderBottomSheet extends BottomSheetDialogFragment {

    public static final String RESULT_INTERVAL = "result_interval";
    public static final String RESULT_UNIT = "result_unit";

    private static final String ARG_REQUEST_KEY = "arg_request_key";
    private static final String ARG_INTERVAL = "arg_interval";
    private static final String ARG_UNIT = "arg_unit";
    private static final String STATE_UNIT = "state_unit";

    private static final String REQUEST_REMINDER_UNIT = "request_custom_reminder_unit";
    private static final String TAG_UNIT_PICKER = "unit_picker";
    private static final String[] UNIT_VALUES = {"MINUTES", "HOURS", "DAYS", "WEEKS"};

    private String requestKey = "";
    private int interval = 1;
    private String unit = "DAYS";

    @NonNull
    public static CustomReminderBottomSheet newInstance(
            @NonNull String requestKey,
            int interval,
            @Nullable String unit
    ) {
        CustomReminderBottomSheet fragment = new CustomReminderBottomSheet();
        Bundle args = new Bundle();
        args.putString(ARG_REQUEST_KEY, requestKey);
        args.putInt(ARG_INTERVAL, Math.max(1, interval));
        args.putString(ARG_UNIT, unitValueForIndex(resolveUnitIndex(unit)));
        fragment.setArguments(args);
        return fragment;
    }

    @VisibleForTesting
    static int resolveUnitIndex(@Nullable String unitValue) {
        if (unitValue == null) {
            return 2; // Default DAYS
        }
        for (int i = 0; i < UNIT_VALUES.length; i++) {
            if (UNIT_VALUES[i].equals(unitValue)) {
                return i;
            }
        }
        return 2; // Default DAYS
    }

    @VisibleForTesting
    @NonNull
    static String unitValueForIndex(int index) {
        if (index < 0 || index >= UNIT_VALUES.length) {
            return "DAYS";
        }
        return UNIT_VALUES[index];
    }

    @VisibleForTesting
    static int parseReminderInterval(@Nullable String rawText) {
        if (rawText == null) {
            return 1;
        }
        String trimmed = rawText.trim();
        if (trimmed.isEmpty()) {
            return 1;
        }
        try {
            return Math.max(1, Integer.parseInt(trimmed));
        } catch (NumberFormatException e) {
            return 1;
        }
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
            View view = getDialog().findViewById(com.google.android.material.R.id.design_bottom_sheet);
            if (view != null) {
                view.setBackgroundColor(Color.TRANSPARENT);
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
        return inflater.inflate(R.layout.bottom_sheet_custom_reminder, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        Bundle args = getArguments();
        if (args != null) {
            requestKey = args.getString(ARG_REQUEST_KEY, "");
            interval = Math.max(1, args.getInt(ARG_INTERVAL, 1));
            unit = unitValueForIndex(resolveUnitIndex(args.getString(ARG_UNIT, "DAYS")));
        }
        if (savedInstanceState != null) {
            unit = unitValueForIndex(resolveUnitIndex(savedInstanceState.getString(STATE_UNIT, unit)));
        }

        EditText editInterval = view.findViewById(R.id.edit_reminder_interval);
        AutoCompleteTextView spinnerUnit = view.findViewById(R.id.spinner_reminder_unit);

        if (savedInstanceState == null) {
            editInterval.setText(String.valueOf(interval));
        }

        String[] units = {
                getString(R.string.unit_minutes),
                getString(R.string.unit_hours),
                getString(R.string.unit_days),
                getString(R.string.unit_weeks)
        };

        spinnerUnit.setText(units[resolveUnitIndex(unit)], false);

        getChildFragmentManager().setFragmentResultListener(
                REQUEST_REMINDER_UNIT,
                getViewLifecycleOwner(),
                (reqKey, result) -> {
                    int pos = result.getInt(ListPickerBottomSheet.RESULT_POSITION, 2);
                    unit = unitValueForIndex(pos);
                    spinnerUnit.setText(units[resolveUnitIndex(unit)], false);
                }
        );

        spinnerUnit.setOnClickListener(v -> {
            if (getChildFragmentManager().findFragmentByTag(TAG_UNIT_PICKER) != null) {
                return;
            }
            ListPickerBottomSheet.newInstance(
                    REQUEST_REMINDER_UNIT,
                    getString(R.string.unit_title),
                    units,
                    null
            ).show(getChildFragmentManager(), TAG_UNIT_PICKER);
        });

        view.findViewById(R.id.btn_close).setOnClickListener(v -> dismiss());
        MaterialButton btnDone = view.findViewById(R.id.btn_done);
        int themeColor = new PreferencesManager(requireContext()).getAppTextColor(Color.GRAY);
        int onThemeColor = PreferencesManager.getContrastColor(themeColor);
        if (btnDone != null) {
            btnDone.setBackgroundTintList(ColorStateList.valueOf(themeColor));
            btnDone.setTextColor(onThemeColor);
            btnDone.setOnClickListener(v -> {
                int finalInterval = parseReminderInterval(editInterval.getText().toString());
                if (!requestKey.isEmpty()) {
                    Bundle result = new Bundle();
                    result.putInt(RESULT_INTERVAL, finalInterval);
                    result.putString(RESULT_UNIT, unit);
                    getParentFragmentManager().setFragmentResult(requestKey, result);
                }
                dismiss();
            });
        }
        TextInputLayout layoutInterval = view.findViewById(R.id.layout_reminder_interval);
        TextInputLayout layoutUnit = view.findViewById(R.id.layout_reminder_unit);
        if (layoutInterval != null) layoutInterval.setBoxStrokeColor(themeColor);
        if (layoutUnit != null) layoutUnit.setBoxStrokeColor(themeColor);
    }

    @Override
    public void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putString(STATE_UNIT, unit);
    }
}
