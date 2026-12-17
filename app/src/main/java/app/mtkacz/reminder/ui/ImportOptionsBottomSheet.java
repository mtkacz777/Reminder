package app.mtkacz.reminder.ui;

import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.RadioButton;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialogFragment;
import com.google.android.material.button.MaterialButton;

import app.mtkacz.reminder.R;
import app.mtkacz.reminder.util.PreferencesManager;

/**
 * {@link BottomSheetDialogFragment} presented when importing a CSV backup file, allowing the user
 * to choose between merging imported tasks with existing tasks (skipping duplicates) or replacing
 * all current tasks.
 */
public class ImportOptionsBottomSheet extends BottomSheetDialogFragment {

    public static final String RESULT_URI = "result_uri";
    public static final String RESULT_REPLACE_EXISTING = "result_replace_existing";

    private static final String ARG_REQUEST_KEY = "arg_request_key";
    private static final String ARG_URI = "arg_uri";
    private static final String STATE_REPLACE_EXISTING = "state_replace_existing";

    private boolean replaceExisting = false;

    @NonNull
    public static ImportOptionsBottomSheet newInstance(@NonNull String requestKey, @NonNull Uri uri) {
        ImportOptionsBottomSheet sheet = new ImportOptionsBottomSheet();
        Bundle args = new Bundle();
        args.putString(ARG_REQUEST_KEY, requestKey);
        args.putParcelable(ARG_URI, uri);
        sheet.setArguments(args);
        return sheet;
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
        return inflater.inflate(R.layout.dialog_import_options, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        if (savedInstanceState != null) {
            replaceExisting = savedInstanceState.getBoolean(STATE_REPLACE_EXISTING, false);
        }

        RadioButton radioAppend = view.findViewById(R.id.radio_import_append);
        RadioButton radioReplace = view.findViewById(R.id.radio_import_replace);
        MaterialButton btnConfirm = view.findViewById(R.id.btn_import_confirm);

        int themeColor = new PreferencesManager(requireContext()).getAppTextColor(Color.GRAY);
        int onThemeColor = PreferencesManager.getContrastColor(themeColor);
        ColorStateList themeTint = ColorStateList.valueOf(themeColor);

        radioAppend.setButtonTintList(themeTint);
        radioReplace.setButtonTintList(themeTint);
        btnConfirm.setBackgroundTintList(themeTint);
        btnConfirm.setTextColor(onThemeColor);

        radioAppend.setChecked(!replaceExisting);
        radioReplace.setChecked(replaceExisting);

        view.findViewById(R.id.layout_import_append).setOnClickListener(v -> {
            replaceExisting = false;
            radioAppend.setChecked(true);
            radioReplace.setChecked(false);
        });

        view.findViewById(R.id.layout_import_replace).setOnClickListener(v -> {
            replaceExisting = true;
            radioAppend.setChecked(false);
            radioReplace.setChecked(true);
        });

        view.findViewById(R.id.btn_close).setOnClickListener(v -> dismiss());
        btnConfirm.setOnClickListener(v -> {
            Bundle args = getArguments();
            String requestKey = args != null ? args.getString(ARG_REQUEST_KEY) : null;
            Uri uri = args != null ? args.getParcelable(ARG_URI, Uri.class) : null;
            if (requestKey != null && !requestKey.isEmpty() && uri != null) {
                Bundle result = new Bundle();
                result.putParcelable(RESULT_URI, uri);
                result.putBoolean(RESULT_REPLACE_EXISTING, replaceExisting);
                getParentFragmentManager().setFragmentResult(requestKey, result);
            }
            dismiss();
        });
    }

    @Override
    public void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putBoolean(STATE_REPLACE_EXISTING, replaceExisting);
    }
}
