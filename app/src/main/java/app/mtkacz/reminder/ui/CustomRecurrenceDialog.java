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
import android.widget.RadioButton;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialogFragment;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.button.MaterialButtonToggleGroup;
import com.google.android.material.color.MaterialColors;
import com.google.android.material.textfield.TextInputLayout;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import app.mtkacz.reminder.R;
import app.mtkacz.reminder.util.PickerHelper;
import app.mtkacz.reminder.util.PreferencesManager;
import app.mtkacz.reminder.util.RecurrenceUtils;

/**
 * Material 3 {@link BottomSheetDialogFragment} for configuring custom task recurrence rules
 * (interval, unit: day/week/month/year, weekday selection chips, and end condition: forever,
 * until date, or after {@code N} occurrences), returning results via
 * {@link androidx.fragment.app.FragmentResultListener}.
 */
public class CustomRecurrenceDialog extends BottomSheetDialogFragment {

    public static final String RESULT_TYPE = "result_type";
    public static final String RESULT_INTERVAL = "result_interval";
    public static final String RESULT_DAYS = "result_days";
    public static final String RESULT_END_TYPE = "result_end_type";
    public static final String RESULT_END_DATE = "result_end_date";
    public static final String RESULT_END_OCCURRENCES = "result_end_occurrences";

    private static final String ARG_REQUEST_KEY = "arg_request_key";
    private static final String ARG_TYPE = "arg_type";
    private static final String ARG_INTERVAL = "arg_interval";
    private static final String ARG_DAYS = "arg_days";
    private static final String ARG_END_TYPE = "arg_end_type";
    private static final String ARG_END_DATE = "arg_end_date";
    private static final String ARG_END_OCCURRENCES = "arg_end_occurrences";

    private static final String STATE_SELECTED_UNIT_TYPE = "state_selected_unit_type";
    private static final String STATE_SELECTED_END_OPTION_ID = "state_selected_end_option_id";
    private static final String STATE_END_CALENDAR_MILLIS = "state_end_calendar_millis";

    private static final String REQUEST_RECURRENCE_UNIT = "request_custom_recurrence_unit";
    private static final String TAG_UNIT_PICKER = "recurrence_unit_picker";

    private static final String[] UNIT_TYPES = {"DAILY", "WEEKLY", "MONTHLY", "YEARLY"};

    private String requestKey = "";
    private EditText editInterval;
    private EditText editOccurrences;
    private AutoCompleteTextView spinnerUnit;
    private MaterialButtonToggleGroup toggleGroupDays;
    private View layoutDays;
    private TextInputLayout layoutOccurrences;
    private TextInputLayout layoutInterval;
    private TextInputLayout layoutUnit;
    private RadioButton radioForever;
    private RadioButton radioUntilDate;
    private RadioButton radioAfterOccurrences;
    private MaterialButton btnEndDate;
    private MaterialButton btnDone;
    private LocalDate selectedEndDate = LocalDate.now();
    private final DateTimeFormatter endDateFormat =
            DateTimeFormatter.ofPattern("d MMM yyyy", Locale.getDefault());

    private int selectedEndOptionId = R.id.radio_forever_custom;
    private int currentThemeColor = Color.GRAY;
    private String selectedUnitType = "WEEKLY";

    private String initialType = "WEEKLY";
    private int initialInterval = 1;
    private String initialDays = "";
    private String initialEndType = "FOREVER";
    private long initialEndDate = 0;
    private int initialEndOccurrences = 1;

    @NonNull
    public static CustomRecurrenceDialog newInstance(
            @NonNull String requestKey,
            @Nullable String type,
            int interval,
            @Nullable String days,
            @Nullable String endType,
            long endDate,
            int endOccurrences
    ) {
        CustomRecurrenceDialog fragment = new CustomRecurrenceDialog();
        Bundle args = new Bundle();
        args.putString(ARG_REQUEST_KEY, requestKey);
        args.putString(ARG_TYPE, normalizeUnitType(type));
        args.putInt(ARG_INTERVAL, Math.max(1, interval));
        args.putString(ARG_DAYS, days != null ? days : "");
        args.putString(ARG_END_TYPE, endType != null ? endType : "FOREVER");
        args.putLong(ARG_END_DATE, endDate);
        args.putInt(ARG_END_OCCURRENCES, Math.max(1, endOccurrences));
        fragment.setArguments(args);
        return fragment;
    }

    @VisibleForTesting
    @NonNull
    static String normalizeUnitType(@Nullable String type) {
        if (type == null) {
            return "WEEKLY";
        }
        return switch (type) {
            case "DAILY", "WEEKLY", "MONTHLY", "YEARLY" -> type;
            default -> "WEEKLY";
        };
    }

    @VisibleForTesting
    @NonNull
    static String unitTypeForIndex(int index) {
        if (index < 0 || index >= UNIT_TYPES.length) {
            return "WEEKLY";
        }
        return UNIT_TYPES[index];
    }

    @VisibleForTesting
    static int parsePositiveInt(@Nullable String rawText, int fallback) {
        if (rawText == null) {
            return Math.max(1, fallback);
        }
        String trimmed = rawText.trim();
        if (trimmed.isEmpty()) {
            return Math.max(1, fallback);
        }
        try {
            return Math.max(1, Integer.parseInt(trimmed));
        } catch (NumberFormatException e) {
            return Math.max(1, fallback);
        }
    }

    @VisibleForTesting
    @NonNull
    static Set<Integer> parseCalendarDaysCsv(@Nullable String daysCsv) {
        Set<Integer> result = new LinkedHashSet<>();
        if (daysCsv == null || daysCsv.isEmpty()) {
            return result;
        }
        for (String token : daysCsv.split(",")) {
            String trimmed = token.trim();
            if (trimmed.isEmpty()) {
                continue;
            }
            try {
                int day = Integer.parseInt(trimmed);
                if (day >= RecurrenceUtils.DAY_SUNDAY && day <= RecurrenceUtils.DAY_SATURDAY) {
                    result.add(day);
                }
            } catch (NumberFormatException ignored) {
            }
        }
        return result;
    }

    @VisibleForTesting
    @NonNull
    static String formatCalendarDaysCsv(@Nullable String unitType, @Nullable List<Integer> selectedCalendarDays) {
        if (!"WEEKLY".equals(unitType) || selectedCalendarDays == null || selectedCalendarDays.isEmpty()) {
            return "";
        }
        List<String> validTokens = new ArrayList<>();
        Set<Integer> seen = new LinkedHashSet<>();
        for (Integer day : selectedCalendarDays) {
            if (day != null
                    && day >= RecurrenceUtils.DAY_SUNDAY
                    && day <= RecurrenceUtils.DAY_SATURDAY
                    && seen.add(day)) {
                validTokens.add(String.valueOf(day));
            }
        }
        return String.join(",", validTokens);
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
        return inflater.inflate(R.layout.dialog_custom_recurrence, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        Bundle args = getArguments();
        if (args != null) {
            requestKey = args.getString(ARG_REQUEST_KEY, "");
            initialType = normalizeUnitType(args.getString(ARG_TYPE, "WEEKLY"));
            initialInterval = args.getInt(ARG_INTERVAL, 1);
            initialDays = args.getString(ARG_DAYS, "");
            initialEndType = args.getString(ARG_END_TYPE, "FOREVER");
            initialEndDate = args.getLong(ARG_END_DATE, 0);
            initialEndOccurrences = args.getInt(ARG_END_OCCURRENCES, 1);
        }

        editInterval = view.findViewById(R.id.edit_interval);
        layoutInterval = view.findViewById(R.id.layout_interval_custom);
        layoutUnit = view.findViewById(R.id.layout_unit_custom);
        spinnerUnit = view.findViewById(R.id.spinner_unit);
        layoutDays = view.findViewById(R.id.layout_days);
        toggleGroupDays = view.findViewById(R.id.toggle_group_days);
        radioForever = view.findViewById(R.id.radio_forever_custom);
        radioUntilDate = view.findViewById(R.id.radio_until_date_custom);
        radioAfterOccurrences = view.findViewById(R.id.radio_after_occurrences_custom);
        btnEndDate = view.findViewById(R.id.button_end_date_custom);
        editOccurrences = view.findViewById(R.id.edit_occurrences_custom);
        layoutOccurrences = view.findViewById(R.id.layout_occurrences_custom);
        btnDone = view.findViewById(R.id.btn_done);

        view.findViewById(R.id.btn_close).setOnClickListener(v -> dismiss());
        btnDone.setOnClickListener(v -> saveAndDismiss());

        setupUnitSpinner();
        setupEndOptions();
        applyThemeColor(view);
        applyStateOrInitialValues(savedInstanceState);
    }

    @Override
    public void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putString(STATE_SELECTED_UNIT_TYPE, selectedUnitType);
        outState.putInt(STATE_SELECTED_END_OPTION_ID, selectedEndOptionId);
        outState.putLong(STATE_END_CALENDAR_MILLIS, RecurrenceUtils.getStartOfDayMillis(selectedEndDate));
    }

    private ColorStateList createActiveBoxStrokeColors(int activeColor) {
        return new ColorStateList(
                new int[][]{
                        new int[]{-android.R.attr.state_enabled},
                        new int[]{android.R.attr.state_focused},
                        new int[]{android.R.attr.state_hovered},
                        new int[]{}
                },
                new int[]{Color.GRAY, activeColor, activeColor, activeColor}
        );
    }

    private void applyThemeColor(@NonNull View view) {
        currentThemeColor = new PreferencesManager(requireContext()).getAppTextColor(Color.GRAY);
        int onThemeColor = PreferencesManager.getContrastColor(currentThemeColor);
        ColorStateList themeTint = ColorStateList.valueOf(currentThemeColor);

        ColorStateList activeBoxStroke = createActiveBoxStrokeColors(currentThemeColor);
        if (layoutInterval != null) {
            layoutInterval.setBoxStrokeColorStateList(activeBoxStroke);
            layoutInterval.setBoxStrokeColor(currentThemeColor);
        }
        if (layoutUnit != null) {
            layoutUnit.setBoxStrokeColorStateList(activeBoxStroke);
            layoutUnit.setBoxStrokeColor(currentThemeColor);
        }

        for (RadioButton rb : new RadioButton[]{radioForever, radioUntilDate, radioAfterOccurrences}) {
            if (rb != null) {
                rb.setButtonTintList(themeTint);
            }
        }

        if (btnDone != null) {
            btnDone.setBackgroundTintList(themeTint);
            btnDone.setTextColor(onThemeColor);
        }

        int onSurface = MaterialColors.getColor(
                view, com.google.android.material.R.attr.colorOnSurface, Color.BLACK);
        ColorStateList dayBgTint = new ColorStateList(
                new int[][]{new int[]{android.R.attr.state_checked}, new int[]{}},
                new int[]{currentThemeColor, Color.TRANSPARENT}
        );
        ColorStateList dayTextTint = new ColorStateList(
                new int[][]{new int[]{android.R.attr.state_checked}, new int[]{}},
                new int[]{onThemeColor, onSurface}
        );
        for (int id : new int[]{R.id.day_mon, R.id.day_tue, R.id.day_wed, R.id.day_thu, R.id.day_fri, R.id.day_sat, R.id.day_sun}) {
            MaterialButton dayBtn = view.findViewById(id);
            if (dayBtn != null) {
                dayBtn.setBackgroundTintList(dayBgTint);
                dayBtn.setTextColor(dayTextTint);
            }
        }

        updateEndOptionStates();
    }

    private void setupUnitSpinner() {
        String[] units = {
                getString(R.string.day),
                getString(R.string.week),
                getString(R.string.month),
                getString(R.string.year)
        };

        getChildFragmentManager().setFragmentResultListener(
                REQUEST_RECURRENCE_UNIT,
                getViewLifecycleOwner(),
                (reqKey, result) -> {
                    int position = result.getInt(ListPickerBottomSheet.RESULT_POSITION, 1);
                    selectedUnitType = unitTypeForIndex(position);
                    updateUnitDisplay();
                }
        );

        spinnerUnit.setOnClickListener(v -> {
            if (getChildFragmentManager().findFragmentByTag(TAG_UNIT_PICKER) != null) {
                return;
            }
            ListPickerBottomSheet.newInstance(
                    REQUEST_RECURRENCE_UNIT,
                    getString(R.string.unit_title),
                    units,
                    null
            ).show(getChildFragmentManager(), TAG_UNIT_PICKER);
        });
    }

    private void updateUnitDisplay() {
        String unitText = switch (selectedUnitType) {
            case "DAILY" -> getString(R.string.day);
            case "MONTHLY" -> getString(R.string.month);
            case "YEARLY" -> getString(R.string.year);
            default -> getString(R.string.week);
        };
        spinnerUnit.setText(unitText, false);
        layoutDays.setVisibility("WEEKLY".equals(selectedUnitType) ? View.VISIBLE : View.GONE);
    }

    private String formatEndDate() {
        return endDateFormat.format(selectedEndDate);
    }

    private void selectEndOption(int optionId) {
        selectedEndOptionId = optionId;
        radioForever.setChecked(optionId == R.id.radio_forever_custom);
        radioUntilDate.setChecked(optionId == R.id.radio_until_date_custom);
        radioAfterOccurrences.setChecked(optionId == R.id.radio_after_occurrences_custom);
        updateEndOptionStates();
    }

    private void updateEndOptionStates() {
        boolean isUntilDate = selectedEndOptionId == R.id.radio_until_date_custom;
        boolean isAfterOccurrences = selectedEndOptionId == R.id.radio_after_occurrences_custom;

        btnEndDate.setEnabled(isUntilDate);
        btnEndDate.setAlpha(isUntilDate ? 1.0f : 0.45f);
        int dateColor = isUntilDate ? currentThemeColor : Color.GRAY;
        btnEndDate.setTextColor(dateColor);
        btnEndDate.setStrokeColor(ColorStateList.valueOf(dateColor));

        layoutOccurrences.setEnabled(isAfterOccurrences);
        editOccurrences.setEnabled(isAfterOccurrences);
        layoutOccurrences.setAlpha(isAfterOccurrences ? 1.0f : 0.45f);
        int occColor = isAfterOccurrences ? currentThemeColor : Color.GRAY;
        layoutOccurrences.setBoxStrokeColorStateList(createActiveBoxStrokeColors(occColor));
        layoutOccurrences.setBoxStrokeColor(occColor);
        layoutOccurrences.refreshDrawableState();

        if (!isAfterOccurrences && editOccurrences.hasFocus()) {
            editOccurrences.clearFocus();
        }
    }

    private void setupEndOptions() {
        btnEndDate.setText(formatEndDate());

        radioForever.setOnClickListener(v -> selectEndOption(R.id.radio_forever_custom));
        radioUntilDate.setOnClickListener(v -> selectEndOption(R.id.radio_until_date_custom));
        radioAfterOccurrences.setOnClickListener(v -> selectEndOption(R.id.radio_after_occurrences_custom));

        btnEndDate.setOnClickListener(v -> PickerHelper.showDatePicker(
                requireContext(),
                getChildFragmentManager(),
                "custom_recurrence_end_date_picker",
                R.string.select_end_date,
                selectedEndDate,
                pickedDate -> {
                    selectedEndDate = pickedDate;
                    btnEndDate.setText(formatEndDate());
                }));
    }

    private void applyStateOrInitialValues(@Nullable Bundle savedInstanceState) {
        if (savedInstanceState != null) {
            selectedUnitType = normalizeUnitType(
                    savedInstanceState.getString(STATE_SELECTED_UNIT_TYPE, initialType)
            );
            long savedEndMillis = savedInstanceState.getLong(STATE_END_CALENDAR_MILLIS, 0L);
            if (savedEndMillis > 0) {
                selectedEndDate = RecurrenceUtils.toLocalDate(savedEndMillis);
                btnEndDate.setText(formatEndDate());
            }
            updateUnitDisplay();
            selectEndOption(savedInstanceState.getInt(STATE_SELECTED_END_OPTION_ID, R.id.radio_forever_custom));
            return;
        }

        editInterval.setText(String.valueOf(initialInterval));
        selectedUnitType = normalizeUnitType(initialType);
        updateUnitDisplay();

        if ("WEEKLY".equals(selectedUnitType) && !initialDays.isEmpty()) {
            for (int day : parseCalendarDaysCsv(initialDays)) {
                if (day == RecurrenceUtils.DAY_MONDAY) toggleGroupDays.check(R.id.day_mon);
                else if (day == RecurrenceUtils.DAY_TUESDAY) toggleGroupDays.check(R.id.day_tue);
                else if (day == RecurrenceUtils.DAY_WEDNESDAY) toggleGroupDays.check(R.id.day_wed);
                else if (day == RecurrenceUtils.DAY_THURSDAY) toggleGroupDays.check(R.id.day_thu);
                else if (day == RecurrenceUtils.DAY_FRIDAY) toggleGroupDays.check(R.id.day_fri);
                else if (day == RecurrenceUtils.DAY_SATURDAY) toggleGroupDays.check(R.id.day_sat);
                else if (day == RecurrenceUtils.DAY_SUNDAY) toggleGroupDays.check(R.id.day_sun);
            }
        }

        if ("UNTIL_DATE".equals(initialEndType)) {
            if (initialEndDate > 0) {
                selectedEndDate = RecurrenceUtils.toLocalDate(initialEndDate);
                btnEndDate.setText(formatEndDate());
            }
            selectEndOption(R.id.radio_until_date_custom);
        } else if ("AFTER_OCCURRENCES".equals(initialEndType)) {
            editOccurrences.setText(String.valueOf(initialEndOccurrences));
            selectEndOption(R.id.radio_after_occurrences_custom);
        } else {
            selectEndOption(R.id.radio_forever_custom);
        }
    }

    private void saveAndDismiss() {
        int interval = parsePositiveInt(editInterval.getText().toString(), 1);

        List<Integer> selectedDays = new ArrayList<>();
        if ("WEEKLY".equals(selectedUnitType)) {
            for (int id : toggleGroupDays.getCheckedButtonIds()) {
                if (id == R.id.day_mon) selectedDays.add(RecurrenceUtils.DAY_MONDAY);
                else if (id == R.id.day_tue) selectedDays.add(RecurrenceUtils.DAY_TUESDAY);
                else if (id == R.id.day_wed) selectedDays.add(RecurrenceUtils.DAY_WEDNESDAY);
                else if (id == R.id.day_thu) selectedDays.add(RecurrenceUtils.DAY_THURSDAY);
                else if (id == R.id.day_fri) selectedDays.add(RecurrenceUtils.DAY_FRIDAY);
                else if (id == R.id.day_sat) selectedDays.add(RecurrenceUtils.DAY_SATURDAY);
                else if (id == R.id.day_sun) selectedDays.add(RecurrenceUtils.DAY_SUNDAY);
            }
        }
        String daysCsv = formatCalendarDaysCsv(selectedUnitType, selectedDays);

        String endType = "FOREVER";
        if (selectedEndOptionId == R.id.radio_until_date_custom) {
            endType = "UNTIL_DATE";
        } else if (selectedEndOptionId == R.id.radio_after_occurrences_custom) {
            endType = "AFTER_OCCURRENCES";
        }

        int occ = parsePositiveInt(editOccurrences.getText().toString(), 10);

        if (!requestKey.isEmpty()) {
            Bundle result = new Bundle();
            result.putString(RESULT_TYPE, selectedUnitType);
            result.putInt(RESULT_INTERVAL, interval);
            result.putString(RESULT_DAYS, daysCsv);
            result.putString(RESULT_END_TYPE, endType);
            result.putLong(RESULT_END_DATE, RecurrenceUtils.getStartOfDayMillis(selectedEndDate));
            result.putInt(RESULT_END_OCCURRENCES, occ);
            getParentFragmentManager().setFragmentResult(requestKey, result);
        }
        dismiss();
    }
}
