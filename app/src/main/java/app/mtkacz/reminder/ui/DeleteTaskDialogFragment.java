package app.mtkacz.reminder.ui;

import android.app.Dialog;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;
import androidx.fragment.app.DialogFragment;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import app.mtkacz.reminder.R;
import app.mtkacz.reminder.util.PreferencesManager;

/**
 * Shared confirmation dialog for deleting either a single occurrence or an entire recurring task series,
 * delivering the user's choice via {@link androidx.fragment.app.FragmentResultListener}.
 */
public class DeleteTaskDialogFragment extends DialogFragment {

    public static final String RESULT_TASK_ID = "result_task_id";
    public static final String RESULT_OCCURRENCE_DATE = "result_occurrence_date";
    public static final String RESULT_DELETE_ALL = "result_delete_all";

    private static final String ARG_REQUEST_KEY = "arg_request_key";
    private static final String ARG_TASK_ID = "arg_task_id";
    private static final String ARG_OCCURRENCE_DATE = "arg_occurrence_date";
    private static final String ARG_IS_RECURRING = "arg_is_recurring";
    private static final String STATE_DELETE_SERIES = "state_delete_series";

    private boolean deleteSeriesSelected = false;

    @NonNull
    public static DeleteTaskDialogFragment newInstance(
            @NonNull String requestKey,
            int taskId,
            long occurrenceDate,
            boolean isRecurring
    ) {
        DeleteTaskDialogFragment fragment = new DeleteTaskDialogFragment();
        Bundle args = new Bundle();
        args.putString(ARG_REQUEST_KEY, requestKey);
        args.putInt(ARG_TASK_ID, taskId);
        args.putLong(ARG_OCCURRENCE_DATE, occurrenceDate);
        args.putBoolean(ARG_IS_RECURRING, isRecurring);
        fragment.setArguments(args);
        return fragment;
    }

    @VisibleForTesting
    static boolean resolveDeleteAll(boolean isRecurring, boolean deleteSeriesSelected) {
        return !isRecurring || deleteSeriesSelected;
    }

    @NonNull
    @Override
    public Dialog onCreateDialog(@Nullable Bundle savedInstanceState) {
        Bundle args = getArguments();
        final String requestKey = args != null ? args.getString(ARG_REQUEST_KEY, "") : "";
        final int taskId = args != null ? args.getInt(ARG_TASK_ID, -1) : -1;
        final long occurrenceDate = args != null ? args.getLong(ARG_OCCURRENCE_DATE, 0L) : 0L;
        final boolean isRecurring = args != null && args.getBoolean(ARG_IS_RECURRING, false);

        if (savedInstanceState != null) {
            deleteSeriesSelected = savedInstanceState.getBoolean(STATE_DELETE_SERIES, false);
        }

        View dialogView = getLayoutInflater().inflate(R.layout.dialog_delete_task, null);
        RadioGroup radioGroup = dialogView.findViewById(R.id.radio_group_delete_options);
        RadioButton radioSingle = dialogView.findViewById(R.id.radio_delete_single);
        RadioButton radioSeries = dialogView.findViewById(R.id.radio_delete_series);
        TextView simpleConfirmText = dialogView.findViewById(R.id.text_delete_simple_confirm);
        TextView messageText = dialogView.findViewById(R.id.text_delete_message);
        Button btnCancel = dialogView.findViewById(R.id.btn_dialog_cancel);
        Button btnOk = dialogView.findViewById(R.id.btn_dialog_ok);

        if (isRecurring) {
            radioGroup.setVisibility(View.VISIBLE);
            messageText.setVisibility(View.VISIBLE);
            simpleConfirmText.setVisibility(View.GONE);
        } else {
            radioGroup.setVisibility(View.GONE);
            messageText.setVisibility(View.GONE);
            simpleConfirmText.setVisibility(View.VISIBLE);
        }

        int themeColor = new PreferencesManager(requireContext()).getAppTextColor(Color.GRAY);
        ColorStateList accentTint = ColorStateList.valueOf(themeColor);
        radioSingle.setButtonTintList(accentTint);
        radioSeries.setButtonTintList(accentTint);
        btnCancel.setTextColor(themeColor);
        btnOk.setTextColor(themeColor);

        radioSeries.setChecked(deleteSeriesSelected);
        radioSingle.setChecked(!deleteSeriesSelected);
        radioGroup.setOnCheckedChangeListener((group, checkedId) ->
                deleteSeriesSelected = (checkedId == R.id.radio_delete_series));

        btnCancel.setOnClickListener(v -> dismiss());
        btnOk.setOnClickListener(v -> {
            if (!requestKey.isEmpty()) {
                Bundle result = new Bundle();
                result.putInt(RESULT_TASK_ID, taskId);
                result.putLong(RESULT_OCCURRENCE_DATE, occurrenceDate);
                result.putBoolean(RESULT_DELETE_ALL, resolveDeleteAll(isRecurring, deleteSeriesSelected));
                getParentFragmentManager().setFragmentResult(requestKey, result);
            }
            dismiss();
        });

        return new MaterialAlertDialogBuilder(requireContext())
                .setView(dialogView)
                .create();
    }

    @Override
    public void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putBoolean(STATE_DELETE_SERIES, deleteSeriesSelected);
    }
}
