package app.mtkacz.reminder.ui;

import android.content.res.ColorStateList;
import android.graphics.Color;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.Menu;
import android.view.MenuInflater;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.activity.OnBackPressedCallback;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.view.MenuProvider;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.Lifecycle;
import androidx.lifecycle.ViewModelProvider;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout;
import androidx.work.WorkInfo;
import androidx.work.WorkManager;

import com.google.android.material.button.MaterialButton;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.UUID;

import app.mtkacz.reminder.R;
import app.mtkacz.reminder.adapter.DayScheduleAdapter;
import app.mtkacz.reminder.sync.SyncScheduler;
import app.mtkacz.reminder.util.DateManager;
import app.mtkacz.reminder.util.EdgeToEdgeHelper;
import app.mtkacz.reminder.util.HorizontalSwipeHelper;
import app.mtkacz.reminder.util.PreferencesManager;

/**
 * Single-day calendar fragment presenting all 24 hours ({@code 00:00}–{@code 23:59}) vertically
 * via {@link DayScheduleAdapter} and {@link DayViewModel}, initially anchored at {@code 06:00}
 * while allowing full scrolling up to {@code 00:00} and down to {@code 23:59}.
 *
 * <p>Supports horizontal swipe navigation between adjacent days ({@link HorizontalSwipeHelper}),
 * pull-to-refresh cloud sync, and bulk completion editing.
 */
public class DayFragment extends Fragment implements RefreshableView {

    private DayViewModel viewModel;
    private RecyclerView recyclerView;
    private LinearLayoutManager layoutManager;
    private SwipeRefreshLayout swipeRefreshLayout;
    private DayScheduleAdapter adapter;
    private TextView textDayHeader;
    private LocalDate currentDisplayDate = DateManager.getInstance().getSelectedDate();
    private final DateTimeFormatter dateFormat =
            DateTimeFormatter.ofPattern("EEEE, d MMMM", Locale.getDefault());
    private boolean isEditMode = false;
    private boolean awaitingRefreshSync = false;
    private UUID lastFinishedSyncWorkId = null;
    private long lastAppliedScrollToken = 0L;
    private final OnBackPressedCallback editModeBackCallback = new OnBackPressedCallback(false) {
        @Override
        public void handleOnBackPressed() {
            setEditMode(false);
        }
    };

    @Nullable
    @Override
    public View onCreateView(
            @NonNull LayoutInflater inflater,
            @Nullable ViewGroup container,
            @Nullable Bundle savedInstanceState
    ) {
        View root = inflater.inflate(R.layout.fragment_day, container, false);

        viewModel = new ViewModelProvider(this, DayViewModel.factory(requireContext()))
                .get(DayViewModel.class);
        currentDisplayDate = DateManager.getInstance().getSelectedDate();
        lastAppliedScrollToken = 0L;

        recyclerView = root.findViewById(R.id.recycler_tasks);
        swipeRefreshLayout = root.findViewById(R.id.swipe_refresh_day);
        textDayHeader = root.findViewById(R.id.text_week_number);
        setupSwipeRefresh();
        EdgeToEdgeHelper.applyBottomPadding(recyclerView);
        EdgeToEdgeHelper.applyBottomPadding(root.findViewById(R.id.layout_edit_actions));

        root.findViewById(R.id.btn_cancel_edit).setOnClickListener(v -> setEditMode(false));
        root.findViewById(R.id.btn_confirm_edit).setOnClickListener(v -> confirmBulkCompletion());

        layoutManager = new LinearLayoutManager(getContext());
        recyclerView.setLayoutManager(layoutManager);
        adapter = new DayScheduleAdapter();
        recyclerView.setAdapter(adapter);
        requireActivity().getOnBackPressedDispatcher().addCallback(getViewLifecycleOwner(), editModeBackCallback);

        requireActivity().addMenuProvider(new MenuProvider() {
            @Override
            public void onCreateMenu(@NonNull Menu menu, @NonNull MenuInflater menuInflater) {
                if (!isEditMode) {
                    MenuItem todayItem = menu.add(0, 101, 0, R.string.today);
                    todayItem.setIcon(R.drawable.ic_today);
                    todayItem.setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM);

                    menu.add(0, 100, 1, R.string.edit).setIcon(R.drawable.ic_edit);
                }
            }

            @Override
            public boolean onMenuItemSelected(@NonNull MenuItem menuItem) {
                if (menuItem.getItemId() == 101) {
                    jumpToToday();
                    return true;
                } else if (menuItem.getItemId() == 100) {
                    setEditMode(true);
                    return true;
                }
                return false;
            }
        }, getViewLifecycleOwner(), Lifecycle.State.RESUMED);

        setupSwipeDetection(root);
        observeViewModel();

        updateHeader();
        viewModel.loadDay(currentDisplayDate, true);
        return root;
    }

    private void observeViewModel() {
        viewModel.getUiState().observe(getViewLifecycleOwner(), state -> {
            if (state == null || adapter == null) {
                return;
            }
            final boolean shouldScrollToInitialHour = state.scrollTriggerToken() != lastAppliedScrollToken;
            final int targetHourPosition = state.initialHourPosition();
            if (shouldScrollToInitialHour) {
                lastAppliedScrollToken = state.scrollTriggerToken();
            }
            adapter.submitItems(state.items(), () -> {
                if (!isAdded() || recyclerView == null || layoutManager == null) {
                    return;
                }
                if (shouldScrollToInitialHour) {
                    layoutManager.scrollToPositionWithOffset(targetHourPosition, 0);
                }
            });
        });

        viewModel.getBulkCompletionFinishedEvent().observe(getViewLifecycleOwner(), event -> {
            if (event == null) {
                return;
            }
            Boolean finished = event.getContentIfNotHandled();
            if (Boolean.TRUE.equals(finished) && isAdded() && getView() != null) {
                setEditMode(false);
            }
        });
    }

    private void jumpToToday() {
        currentDisplayDate = LocalDate.now();
        DateManager.getInstance().setSelectedDate(currentDisplayDate);
        updateHeader();
        viewModel.loadDay(currentDisplayDate, true);
    }

    private void updateHeader() {
        textDayHeader.setText(dateFormat.format(currentDisplayDate));
    }

    private void setupSwipeDetection(@NonNull View root) {
        HorizontalSwipeHelper.OnHorizontalSwipeListener swipeListener =
                new HorizontalSwipeHelper.OnHorizontalSwipeListener() {
                    @Override
                    public void onSwipeRight() {
                        changeDate(-1);
                    }

                    @Override
                    public void onSwipeLeft() {
                        changeDate(1);
                    }
                };
        HorizontalSwipeHelper.attachToRecyclerView(recyclerView, () -> !isEditMode, swipeListener);
        HorizontalSwipeHelper.attachToView(root, true, () -> !isEditMode, swipeListener);
        HorizontalSwipeHelper.attachToView(
                root.findViewById(R.id.layout_day_header),
                true,
                () -> !isEditMode,
                swipeListener
        );
    }

    private void changeDate(int days) {
        currentDisplayDate = currentDisplayDate.plusDays(days);
        DateManager.getInstance().setSelectedDate(currentDisplayDate);
        if (!isAdded() || getView() == null) {
            return;
        }
        updateHeader();
        viewModel.loadDay(currentDisplayDate, true);
    }

    @Override
    public void refreshData() {
        if (!isAdded() || getView() == null || viewModel == null) {
            return;
        }
        LocalDate selectedDate = DateManager.getInstance().getSelectedDate();
        boolean dateChanged = !selectedDate.equals(currentDisplayDate);
        currentDisplayDate = selectedDate;
        updateHeader();
        viewModel.loadDay(currentDisplayDate, dateChanged);
    }

    @Override
    public void onResume() {
        super.onResume();
        LocalDate selectedDate = DateManager.getInstance().getSelectedDate();
        boolean dateChanged = !selectedDate.equals(currentDisplayDate);
        currentDisplayDate = selectedDate;
        applyThemeColor();
        updateSwipeRefreshEnabled();
        updateHeader();
        viewModel.loadDay(currentDisplayDate, dateChanged);
    }

    private void setupSwipeRefresh() {
        if (swipeRefreshLayout == null) {
            return;
        }
        swipeRefreshLayout.setOnRefreshListener(() -> {
            if (getActivity() instanceof MainActivity mainActivity) {
                boolean started = mainActivity.triggerManualSyncFromUi(false);
                if (started) {
                    awaitingRefreshSync = true;
                } else {
                    swipeRefreshLayout.setRefreshing(false);
                }
            } else {
                swipeRefreshLayout.setRefreshing(false);
            }
        });
        updateSwipeRefreshEnabled();

        WorkManager.getInstance(requireContext())
                .getWorkInfosForUniqueWorkLiveData(SyncScheduler.UNIQUE_MANUAL_SYNC)
                .observe(getViewLifecycleOwner(), workInfos -> {
                    if (workInfos == null || workInfos.isEmpty()) {
                        return;
                    }
                    WorkInfo info = workInfos.get(0);
                    if (!info.getState().isFinished()) {
                        return;
                    }
                    if (!awaitingRefreshSync) {
                        lastFinishedSyncWorkId = info.getId();
                        return;
                    }
                    if (info.getId().equals(lastFinishedSyncWorkId)) {
                        return;
                    }
                    lastFinishedSyncWorkId = info.getId();
                    awaitingRefreshSync = false;
                    if (swipeRefreshLayout != null) {
                        swipeRefreshLayout.setRefreshing(false);
                    }
                });
    }

    private void updateSwipeRefreshEnabled() {
        if (swipeRefreshLayout == null || viewModel == null) {
            return;
        }
        boolean canRefresh = !isEditMode && viewModel.isGoogleDriveMode();
        swipeRefreshLayout.setEnabled(canRefresh);
        if (!canRefresh) {
            awaitingRefreshSync = false;
            swipeRefreshLayout.setRefreshing(false);
        }
    }

    private void applyThemeColor() {
        if (viewModel == null) {
            return;
        }
        int appTextColor = viewModel.getAppTextColor(Color.GRAY);
        int onThemeColor = PreferencesManager.getContrastColor(appTextColor);
        if (textDayHeader != null) {
            textDayHeader.setTextColor(appTextColor);
        }
        if (swipeRefreshLayout != null) {
            swipeRefreshLayout.setColorSchemeColors(appTextColor);
        }
        if (adapter != null) {
            adapter.setAppTextColor(appTextColor);
        }
        if (getView() != null) {
            MaterialButton btnConfirm = getView().findViewById(R.id.btn_confirm_edit);
            if (btnConfirm != null) {
                btnConfirm.setBackgroundTintList(ColorStateList.valueOf(appTextColor));
                btnConfirm.setTextColor(onThemeColor);
            }
        }
    }

    private void setEditMode(boolean enabled) {
        isEditMode = enabled;
        editModeBackCallback.setEnabled(enabled);
        updateSwipeRefreshEnabled();
        adapter.setEditMode(enabled);
        if (getView() != null) {
            getView().findViewById(R.id.layout_edit_actions).setVisibility(enabled ? View.VISIBLE : View.GONE);
            if (getActivity() != null) {
                if (getActivity() instanceof MainActivity main) {
                    main.setMainUiVisible(!enabled);
                    if (enabled) {
                        main.setToolbarTitle(getString(R.string.bulk_edit_toolbar_title));
                    } else {
                        main.setToolbarTitle(getString(R.string.app_name));
                    }
                }
                getActivity().invalidateOptionsMenu();
            }
        }
    }

    private void confirmBulkCompletion() {
        if (viewModel == null || adapter == null) {
            return;
        }
        viewModel.applyBulkCompletion(
                adapter.getItemsSnapshot(),
                adapter.getSelectedTaskKeysSnapshot(),
                currentDisplayDate
        );
    }
}
