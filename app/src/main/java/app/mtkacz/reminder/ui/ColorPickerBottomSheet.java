package app.mtkacz.reminder.ui;

import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.HapticFeedbackConstants;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.ColorInt;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;
import androidx.core.graphics.ColorUtils;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialogFragment;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.button.MaterialButtonToggleGroup;
import com.google.android.material.color.MaterialColors;
import com.google.android.material.textfield.TextInputEditText;

import java.util.Locale;

import app.mtkacz.reminder.R;
import app.mtkacz.reminder.ui.view.ColorHueBarView;
import app.mtkacz.reminder.ui.view.ColorSatValView;
import app.mtkacz.reminder.util.ColorPalette;
import app.mtkacz.reminder.util.PreferencesManager;

/**
 * Dual-mode Material 3 {@link BottomSheetDialogFragment} providing both a curated swatch grid
 * ({@link ColorPalette}) and an interactive HSV custom color picker ({@link ColorSatValView},
 * {@link ColorHueBarView}, and hex input) for choosing task card colors or app accent colors.
 */
public class ColorPickerBottomSheet extends BottomSheetDialogFragment {

    public static final String RESULT_COLOR = "result_color";
    public static final String RESULT_NAME = "result_name";

    private static final String ARG_REQUEST_KEY = "arg_request_key";
    private static final String ARG_TITLE = "arg_title";
    private static final String ARG_COLORS = "arg_colors";
    private static final String ARG_NAMES = "arg_names";
    private static final String ARG_SELECTED_COLOR = "arg_selected_color";
    private static final String ARG_DEFAULT_COLOR = "arg_default_color";
    private static final String ARG_DEFAULT_LABEL = "arg_default_label";
    private static final String ARG_DEFAULT_SUBTITLE = "arg_default_subtitle";

    private static final String STATE_CUSTOM_TAB = "state_custom_tab";
    private static final String STATE_HUE = "state_hue";
    private static final String STATE_SAT = "state_sat";
    private static final String STATE_VAL = "state_val";

    private static final int GRID_SPAN_COUNT = 5;
    private static final int FALLBACK_CUSTOM_COLOR = 0xFF1E88E5;

    private String requestKey;
    private int[] colors;
    private String[] names;
    private int selectedColor;
    private int defaultColor;
    private String defaultLabel;
    private String defaultSubtitle;

    private boolean isCustomTab = false;
    private float customHue = 210f;
    private float customSat = 0.85f;
    private float customVal = 0.90f;
    private boolean updatingHexProgrammatically = false;

    private View previewSwatch;
    private TextView selectedNameView;
    private TextView selectedCodeView;
    private MaterialButton defaultButton;
    private View cardPaletteTab;
    private View cardCustomTab;
    private ColorSatValView satValView;
    private ColorHueBarView hueBarView;
    private TextInputEditText editHexCode;
    private MaterialButton btnApplyCustom;

    public static ColorPickerBottomSheet newInstance(
            @NonNull String requestKey,
            @NonNull String title,
            @NonNull int[] colors,
            @NonNull String[] names,
            @ColorInt int selectedColor,
            @ColorInt int defaultColor,
            @NonNull String defaultLabel,
            @NonNull String defaultSubtitle) {
        ColorPickerBottomSheet fragment = new ColorPickerBottomSheet();
        Bundle args = new Bundle();
        args.putString(ARG_REQUEST_KEY, requestKey);
        args.putString(ARG_TITLE, title);
        args.putIntArray(ARG_COLORS, colors);
        args.putStringArray(ARG_NAMES, names);
        args.putInt(ARG_SELECTED_COLOR, selectedColor);
        args.putInt(ARG_DEFAULT_COLOR, defaultColor);
        args.putString(ARG_DEFAULT_LABEL, defaultLabel);
        args.putString(ARG_DEFAULT_SUBTITLE, defaultSubtitle);
        fragment.setArguments(args);
        return fragment;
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
            View bottomSheet = getDialog().findViewById(com.google.android.material.R.id.design_bottom_sheet);
            if (bottomSheet != null) {
                bottomSheet.setBackgroundColor(Color.TRANSPARENT);
                BottomSheetBehavior<View> behavior = BottomSheetBehavior.from(bottomSheet);
                behavior.setSkipCollapsed(true);
                behavior.setState(BottomSheetBehavior.STATE_EXPANDED);
            }
        }
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.bottom_sheet_color_picker, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        Bundle args = getArguments();
        if (args == null) {
            dismiss();
            return;
        }

        requestKey = args.getString(ARG_REQUEST_KEY, "color_picker_result");
        String title = args.getString(ARG_TITLE, getString(R.string.select_task_color));
        colors = args.getIntArray(ARG_COLORS);
        names = args.getStringArray(ARG_NAMES);
        selectedColor = args.getInt(ARG_SELECTED_COLOR, 0);
        defaultColor = args.getInt(ARG_DEFAULT_COLOR, 0);
        defaultLabel = args.getString(ARG_DEFAULT_LABEL, getString(R.string.color_default));
        defaultSubtitle = args.getString(ARG_DEFAULT_SUBTITLE, getString(R.string.color_default_task_subtitle));

        if (savedInstanceState != null) {
            isCustomTab = savedInstanceState.getBoolean(STATE_CUSTOM_TAB, false);
            customHue = savedInstanceState.getFloat(STATE_HUE, 210f);
            customSat = savedInstanceState.getFloat(STATE_SAT, 0.85f);
            customVal = savedInstanceState.getFloat(STATE_VAL, 0.90f);
        } else {
            int initialCustomColor = (selectedColor != Color.TRANSPARENT)
                    ? selectedColor
                    : FALLBACK_CUSTOM_COLOR;
            float[] hsv = new float[3];
            Color.colorToHSV(initialCustomColor, hsv);
            customHue = hsv[0];
            customSat = hsv[1];
            customVal = hsv[2];
            isCustomTab = (selectedColor != defaultColor) && !isColorInPalette(selectedColor);
        }

        TextView titleView = view.findViewById(R.id.text_color_picker_title);
        titleView.setText(title);
        view.findViewById(R.id.btn_close).setOnClickListener(v -> dismiss());

        previewSwatch = view.findViewById(R.id.view_preview_swatch);
        selectedNameView = view.findViewById(R.id.text_selected_color_name);
        selectedCodeView = view.findViewById(R.id.text_selected_color_code);
        defaultButton = view.findViewById(R.id.btn_default_color);
        cardPaletteTab = view.findViewById(R.id.card_palette_tab);
        cardCustomTab = view.findViewById(R.id.card_custom_tab);
        satValView = view.findViewById(R.id.view_sat_val);
        hueBarView = view.findViewById(R.id.view_hue_bar);
        editHexCode = view.findViewById(R.id.edit_hex_code);
        btnApplyCustom = view.findViewById(R.id.btn_apply_custom);

        ViewCompat.setOnApplyWindowInsetsListener(view, (v, insets) -> {
            Insets imeAndNav = insets.getInsets(WindowInsetsCompat.Type.ime() | WindowInsetsCompat.Type.navigationBars());
            v.setPadding(v.getPaddingLeft(), v.getPaddingTop(), v.getPaddingRight(), imeAndNav.bottom);
            return insets;
        });

        setupDefaultButton();
        setupPaletteGrid(view);
        setupCustomTab();
        setupModeToggle(view);
        applyActiveTab(view);
    }

    @Override
    public void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putBoolean(STATE_CUSTOM_TAB, isCustomTab);
        outState.putFloat(STATE_HUE, customHue);
        outState.putFloat(STATE_SAT, customSat);
        outState.putFloat(STATE_VAL, customVal);
    }

    private void setupDefaultButton() {
        defaultButton.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
            deliverResult(defaultColor, defaultLabel);
        });
    }

    private void setupPaletteGrid(@NonNull View view) {
        RecyclerView recyclerView = view.findViewById(R.id.recycler_colors);
        recyclerView.setLayoutManager(new GridLayoutManager(requireContext(), GRID_SPAN_COUNT));
        recyclerView.setAdapter(new SwatchAdapter());
    }

    private void setupCustomTab() {
        satValView.setHue(customHue);
        satValView.setSatVal(customSat, customVal);
        hueBarView.setHue(customHue);

        satValView.setOnSatValChangedListener((sat, val) -> {
            customSat = sat;
            customVal = val;
            onCustomColorChanged(true);
        });

        hueBarView.setOnHueChangedListener(hue -> {
            customHue = hue;
            satValView.setHue(hue);
            onCustomColorChanged(true);
        });

        editHexCode.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                if (updatingHexProgrammatically || s == null) {
                    return;
                }
                Integer parsed = parseSixDigitHexColor(s.toString());
                if (parsed != null) {
                    float[] hsv = new float[3];
                    Color.colorToHSV(parsed, hsv);
                    customHue = hsv[0];
                    customSat = hsv[1];
                    customVal = hsv[2];
                    hueBarView.setHue(customHue);
                    satValView.setHue(customHue);
                    satValView.setSatVal(customSat, customVal);
                    onCustomColorChanged(false);
                }
            }
        });

        editHexCode.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                applyCustomColor(v);
                return true;
            }
            return false;
        });

        btnApplyCustom.setOnClickListener(this::applyCustomColor);
        updateHexFieldFromCustomColor();
        updateApplyButtonAppearance();
    }

    private void applyCustomColor(@NonNull View anchor) {
        anchor.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
        int chosenColor = getCurrentCustomColor();
        deliverResult(chosenColor, resolveColorName(chosenColor));
    }

    private void setupModeToggle(@NonNull View root) {
        MaterialButtonToggleGroup toggleGroup = root.findViewById(R.id.toggle_color_mode);
        MaterialButton btnPalette = root.findViewById(R.id.btn_tab_palette);
        MaterialButton btnCustom = root.findViewById(R.id.btn_tab_custom);

        int themeColor = new PreferencesManager(requireContext()).getAppTextColor(Color.GRAY);
        int onThemeColor = PreferencesManager.getContrastColor(themeColor);
        int onSurface = MaterialColors.getColor(root, com.google.android.material.R.attr.colorOnSurface, Color.GRAY);

        ColorStateList checkedBg = new ColorStateList(
                new int[][]{
                        new int[]{android.R.attr.state_checked},
                        new int[]{}
                },
                new int[]{themeColor, Color.TRANSPARENT}
        );
        ColorStateList checkedText = new ColorStateList(
                new int[][]{
                        new int[]{android.R.attr.state_checked},
                        new int[]{}
                },
                new int[]{onThemeColor, onSurface}
        );

        btnPalette.setBackgroundTintList(checkedBg);
        btnPalette.setTextColor(checkedText);
        btnCustom.setBackgroundTintList(checkedBg);
        btnCustom.setTextColor(checkedText);

        toggleGroup.check(isCustomTab ? R.id.btn_tab_custom : R.id.btn_tab_palette);
        toggleGroup.addOnButtonCheckedListener((group, checkedId, isChecked) -> {
            if (!isChecked) {
                return;
            }
            boolean nextCustom = (checkedId == R.id.btn_tab_custom);
            if (nextCustom != isCustomTab) {
                isCustomTab = nextCustom;
                applyActiveTab(root);
            }
        });
    }

    private void applyActiveTab(@NonNull View root) {
        cardPaletteTab.setVisibility(isCustomTab ? View.GONE : View.VISIBLE);
        cardCustomTab.setVisibility(isCustomTab ? View.VISIBLE : View.GONE);

        if (isCustomTab) {
            updateHexFieldFromCustomColor();
            updateApplyButtonAppearance();
            updatePreviewHeader(root, getCurrentCustomColor(), false);
        } else {
            updatePreviewHeader(root, selectedColor, selectedColor == defaultColor);
        }
    }

    private void onCustomColorChanged(boolean syncHexField) {
        if (syncHexField) {
            updateHexFieldFromCustomColor();
        }
        updateApplyButtonAppearance();
        View root = getView();
        if (root != null) {
            updatePreviewHeader(root, getCurrentCustomColor(), false);
        }
    }

    @ColorInt
    private int getCurrentCustomColor() {
        return Color.HSVToColor(new float[]{customHue, customSat, customVal});
    }

    private void updateHexFieldFromCustomColor() {
        String hex = String.format(Locale.ROOT, "%06X", (0xFFFFFF & getCurrentCustomColor()));
        updatingHexProgrammatically = true;
        editHexCode.setText(hex);
        editHexCode.setSelection(hex.length());
        updatingHexProgrammatically = false;
    }

    private void updateApplyButtonAppearance() {
        int color = getCurrentCustomColor();
        int contrast = PreferencesManager.getContrastColor(color);
        btnApplyCustom.setBackgroundTintList(ColorStateList.valueOf(color));
        btnApplyCustom.setTextColor(contrast);
    }

    private void updatePreviewHeader(@NonNull View root, @ColorInt int displayColor, boolean isDefaultSelected) {
        int onSurface = MaterialColors.getColor(root, com.google.android.material.R.attr.colorOnSurface, Color.GRAY);
        int outline = MaterialColors.getColor(root, com.google.android.material.R.attr.colorOutlineVariant, Color.GRAY);
        int strokePx = dpToPx(1.5f);

        GradientDrawable previewDrawable = new GradientDrawable();
        previewDrawable.setShape(GradientDrawable.OVAL);
        if (displayColor == Color.TRANSPARENT) {
            previewDrawable.setColor(Color.TRANSPARENT);
            previewDrawable.setStroke(dpToPx(2f), outline);
        } else {
            previewDrawable.setColor(displayColor);
            previewDrawable.setStroke(strokePx, ColorUtils.setAlphaComponent(onSurface, 45));
        }
        previewSwatch.setBackground(previewDrawable);

        if (isDefaultSelected) {
            selectedNameView.setText(defaultLabel);
            selectedCodeView.setText(defaultSubtitle);
        } else {
            selectedNameView.setText(resolveColorName(displayColor));
            selectedCodeView.setText(ColorPalette.toHex(displayColor));
        }

        boolean showDefaultActive = !isCustomTab && isDefaultSelected;
        if (showDefaultActive) {
            defaultButton.setIconResource(R.drawable.ic_check);
            defaultButton.setIconSize(dpToPx(16));
            defaultButton.setIconTint(ColorStateList.valueOf(onSurface));
            defaultButton.setStrokeColor(ColorStateList.valueOf(onSurface));
        } else {
            defaultButton.setIcon(null);
            defaultButton.setStrokeColor(ColorStateList.valueOf(outline));
        }
    }

    @VisibleForTesting
    @Nullable
    static Integer parseSixDigitHexColor(@Nullable String raw) {
        if (raw == null) {
            return null;
        }
        String trimmed = raw.trim();
        if (trimmed.length() != 6) {
            return null;
        }
        for (int i = 0; i < 6; i++) {
            char c = trimmed.charAt(i);
            boolean isHex = (c >= '0' && c <= '9')
                    || (c >= 'a' && c <= 'f')
                    || (c >= 'A' && c <= 'F');
            if (!isHex) {
                return null;
            }
        }
        return 0xFF000000 | Integer.parseInt(trimmed, 16);
    }

    @VisibleForTesting
    static boolean isColorInPalette(@Nullable int[] paletteColors, @ColorInt int color) {
        if (paletteColors == null) {
            return false;
        }
        for (int candidate : paletteColors) {
            if (candidate == color) {
                return true;
            }
        }
        return false;
    }

    @VisibleForTesting
    @NonNull
    static String resolveColorName(
            @Nullable int[] paletteColors,
            @Nullable String[] paletteNames,
            @ColorInt int color,
            @ColorInt int defaultColor,
            @NonNull String defaultLabel,
            @NonNull String customLabel
    ) {
        if (color == defaultColor) {
            return defaultLabel;
        }
        if (paletteColors != null && paletteNames != null) {
            int limit = Math.min(paletteColors.length, paletteNames.length);
            for (int i = 0; i < limit; i++) {
                if (paletteColors[i] == color) {
                    return paletteNames[i];
                }
            }
        }
        return customLabel;
    }

    private boolean isColorInPalette(@ColorInt int color) {
        return isColorInPalette(colors, color);
    }

    @NonNull
    private String resolveColorName(@ColorInt int color) {
        return resolveColorName(colors, names, color, defaultColor, defaultLabel, getString(R.string.color_custom));
    }

    private void deliverResult(@ColorInt int color, @NonNull String name) {
        Bundle result = new Bundle();
        result.putInt(RESULT_COLOR, color);
        result.putString(RESULT_NAME, name);
        getParentFragmentManager().setFragmentResult(requestKey, result);
        dismiss();
    }

    private int dpToPx(float dp) {
        return Math.round(dp * getResources().getDisplayMetrics().density);
    }

    private class SwatchAdapter extends RecyclerView.Adapter<SwatchAdapter.ViewHolder> {

        @NonNull
        @Override
        public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            View itemView = LayoutInflater.from(parent.getContext())
                    .inflate(R.layout.item_color_swatch, parent, false);
            return new ViewHolder(itemView);
        }

        @Override
        public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
            int color = colors[position];
            String name = names[position];
            boolean isSelected = (color == selectedColor);

            int onSurface = MaterialColors.getColor(
                    holder.itemView, com.google.android.material.R.attr.colorOnSurface, Color.GRAY);

            GradientDrawable circleDrawable = new GradientDrawable();
            circleDrawable.setShape(GradientDrawable.OVAL);
            circleDrawable.setColor(color);
            circleDrawable.setStroke(dpToPx(1f), ColorUtils.setAlphaComponent(onSurface, 40));
            holder.colorCircle.setBackground(circleDrawable);

            if (isSelected) {
                GradientDrawable ringDrawable = new GradientDrawable();
                ringDrawable.setShape(GradientDrawable.OVAL);
                ringDrawable.setColor(Color.TRANSPARENT);
                ringDrawable.setStroke(dpToPx(2f), onSurface);
                holder.selectionRing.setBackground(ringDrawable);
                holder.selectionRing.setVisibility(View.VISIBLE);

                int contrastColor = PreferencesManager.getContrastColor(color);
                holder.checkIcon.setImageTintList(ColorStateList.valueOf(contrastColor));
                holder.checkIcon.setVisibility(View.VISIBLE);
                holder.colorCircle.setScaleX(0.92f);
                holder.colorCircle.setScaleY(0.92f);
            } else {
                holder.selectionRing.setVisibility(View.INVISIBLE);
                holder.checkIcon.setVisibility(View.GONE);
                holder.colorCircle.setScaleX(1.0f);
                holder.colorCircle.setScaleY(1.0f);
            }

            holder.container.setContentDescription(name);
            holder.container.setSelected(isSelected);
            holder.container.setOnClickListener(v -> {
                v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                deliverResult(color, name);
            });
        }

        @Override
        public int getItemCount() {
            return colors != null ? colors.length : 0;
        }

        static class ViewHolder extends RecyclerView.ViewHolder {
            final FrameLayout container;
            final View selectionRing;
            final View colorCircle;
            final ImageView checkIcon;

            ViewHolder(@NonNull View itemView) {
                super(itemView);
                container = itemView.findViewById(R.id.swatch_container);
                selectionRing = itemView.findViewById(R.id.view_selection_ring);
                colorCircle = itemView.findViewById(R.id.view_color_circle);
                checkIcon = itemView.findViewById(R.id.icon_selected);
            }
        }
    }
}
