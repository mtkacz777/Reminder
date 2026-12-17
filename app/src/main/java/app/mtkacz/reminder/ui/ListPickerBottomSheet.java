package app.mtkacz.reminder.ui;

import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;
import androidx.core.widget.TextViewCompat;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.ListAdapter;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.bottomsheet.BottomSheetDialogFragment;

import java.util.ArrayList;
import java.util.List;

import app.mtkacz.reminder.R;
import app.mtkacz.reminder.util.PreferencesManager;

/**
 * Reusable Material 3 {@link BottomSheetDialogFragment} rendering a titled single-choice list of
 * options (with optional leading icons) backed by a {@link ListAdapter}, delivering the selected
 * index and label via {@link androidx.fragment.app.FragmentResultListener}.
 */
public class ListPickerBottomSheet extends BottomSheetDialogFragment {

    public static final String RESULT_POSITION = "result_position";
    public static final String RESULT_ITEM = "result_item";

    private static final String ARG_REQUEST_KEY = "arg_request_key";
    private static final String ARG_TITLE = "arg_title";
    private static final String ARG_ITEMS = "arg_items";
    private static final String ARG_ICONS = "arg_icons";

    private String requestKey = "";
    private String[] items;

    @NonNull
    public static ListPickerBottomSheet newInstance(
            @NonNull String requestKey,
            @NonNull String title,
            @NonNull String[] items,
            @Nullable int[] icons
    ) {
        ListPickerBottomSheet fragment = new ListPickerBottomSheet();
        Bundle args = new Bundle();
        args.putString(ARG_REQUEST_KEY, requestKey);
        args.putString(ARG_TITLE, title);
        args.putStringArray(ARG_ITEMS, items);
        if (icons != null) {
            args.putIntArray(ARG_ICONS, icons);
        }
        fragment.setArguments(args);
        return fragment;
    }

    @VisibleForTesting
    static boolean isValidSelection(int position, @Nullable String[] items) {
        return items != null && position >= 0 && position < items.length;
    }

    @VisibleForTesting
    static int resolveIconRes(int position, @Nullable int[] icons) {
        if (icons == null || position < 0 || position >= icons.length) {
            return 0;
        }
        return icons[position];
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
        return inflater.inflate(R.layout.bottom_sheet_list_picker, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        Bundle args = getArguments();
        if (args == null) {
            dismiss();
            return;
        }

        requestKey = args.getString(ARG_REQUEST_KEY, "");
        String title = args.getString(ARG_TITLE, "");
        items = args.getStringArray(ARG_ITEMS);
        int[] icons = args.getIntArray(ARG_ICONS);

        int themeColor = new PreferencesManager(requireContext()).getAppTextColor(Color.GRAY);

        ((TextView) view.findViewById(R.id.text_picker_title)).setText(title);
        view.findViewById(R.id.btn_close).setOnClickListener(v -> dismiss());

        RecyclerView recyclerView = view.findViewById(R.id.recycler_options);
        recyclerView.setLayoutManager(new LinearLayoutManager(requireContext()));
        OptionsAdapter optionsAdapter = new OptionsAdapter(themeColor);
        recyclerView.setAdapter(optionsAdapter);

        List<OptionItem> optionItems = new ArrayList<>();
        if (items != null) {
            for (int i = 0; i < items.length; i++) {
                String label = items[i] != null ? items[i] : "";
                optionItems.add(new OptionItem(i, label, resolveIconRes(i, icons)));
            }
        }
        optionsAdapter.submitList(optionItems);
    }

    private void deliverSelectionAndDismiss(int position) {
        if (!requestKey.isEmpty() && isValidSelection(position, items)) {
            Bundle result = new Bundle();
            result.putInt(RESULT_POSITION, position);
            result.putString(RESULT_ITEM, items[position]);
            getParentFragmentManager().setFragmentResult(requestKey, result);
        }
        dismiss();
    }

    private record OptionItem(int position, @NonNull String label, int iconRes) {
    }

    private class OptionsAdapter extends ListAdapter<OptionItem, OptionsAdapter.ViewHolder> {

        private static final DiffUtil.ItemCallback<OptionItem> DIFF_CALLBACK =
                new DiffUtil.ItemCallback<>() {
                    @Override
                    public boolean areItemsTheSame(@NonNull OptionItem oldItem, @NonNull OptionItem newItem) {
                        return oldItem.position() == newItem.position();
                    }

                    @Override
                    public boolean areContentsTheSame(@NonNull OptionItem oldItem, @NonNull OptionItem newItem) {
                        return oldItem.equals(newItem);
                    }
                };

        private final ColorStateList iconTint;

        OptionsAdapter(int themeColor) {
            super(DIFF_CALLBACK);
            this.iconTint = ColorStateList.valueOf(themeColor);
        }

        @NonNull
        @Override
        public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            View view = LayoutInflater.from(parent.getContext())
                    .inflate(R.layout.item_dropdown_with_icon, parent, false);
            return new ViewHolder(view);
        }

        @Override
        public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
            OptionItem item = getItem(position);
            holder.text.setText(item.label());
            holder.text.setCompoundDrawablesRelativeWithIntrinsicBounds(item.iconRes(), 0, 0, 0);
            TextViewCompat.setCompoundDrawableTintList(holder.text, item.iconRes() != 0 ? iconTint : null);

            holder.itemView.setOnClickListener(v -> deliverSelectionAndDismiss(item.position()));
        }

        static class ViewHolder extends RecyclerView.ViewHolder {
            final TextView text;

            ViewHolder(@NonNull View v) {
                super(v);
                text = v.findViewById(R.id.text);
            }
        }
    }
}
