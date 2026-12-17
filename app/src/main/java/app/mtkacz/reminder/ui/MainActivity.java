package app.mtkacz.reminder.ui;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.InsetDrawable;
import android.graphics.drawable.RippleDrawable;
import android.graphics.drawable.StateListDrawable;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.Uri;
import android.os.Bundle;
import android.view.MenuItem;
import android.view.View;
import android.widget.Toast;

import androidx.activity.OnBackPressedCallback;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.IntentSenderRequest;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.ActionBarDrawerToggle;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.ColorUtils;
import androidx.core.view.GravityCompat;
import androidx.drawerlayout.widget.DrawerLayout;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;
import androidx.work.WorkManager;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.color.MaterialColors;
import com.google.android.material.floatingactionbutton.FloatingActionButton;
import com.google.android.material.navigation.NavigationView;
import com.google.android.material.snackbar.Snackbar;

import app.mtkacz.reminder.BuildConfig;
import app.mtkacz.reminder.R;
import app.mtkacz.reminder.sync.GoogleAuthManager;
import app.mtkacz.reminder.sync.SyncEngine;
import app.mtkacz.reminder.sync.SyncScheduler;
import app.mtkacz.reminder.ui.MainViewModel.MainUiEvent;
import app.mtkacz.reminder.ui.MainViewModel.UndoPromptInfo;
import app.mtkacz.reminder.util.AlarmHelper;
import app.mtkacz.reminder.util.DateManager;
import app.mtkacz.reminder.util.EdgeToEdgeHelper;
import app.mtkacz.reminder.util.PreferencesManager;

/**
 * Primary host activity managing navigation across calendar views ({@link ScheduleFragment},
 * {@link DayFragment}, {@link WeekFragment}, and {@link MonthFragment}), navigation drawer actions,
 * quick task creation, CSV import/export flows, Google Drive onboarding/re-authentication,
 * runtime notification/exact-alarm permission prompts, and undo-delete {@link Snackbar} presentation.
 *
 * <p>Observes {@link MainViewModel} state and one-time events while delegating business logic,
 * file I/O, and repository mutations to the ViewModel layer.
 */
public class MainActivity extends AppCompatActivity {

    private static final String STATE_CURRENT_VIEW_ID = "current_view_id";
    private static final String STATE_SELECTED_DATE_MILLIS = "selected_date_millis";
    private static final String REQUEST_SYNC_ONBOARDING = "request_sync_onboarding";
    private static final String REQUEST_IMPORT_OPTIONS = "request_import_options";
    private static final String REQUEST_EXACT_ALARM_PROMPT = "request_exact_alarm_prompt";
    private static final String TAG_EXACT_ALARM_PROMPT = "exact_alarm_prompt";
    private static final String TAG_ABOUT_SHEET = "about_sheet";

    private MainViewModel viewModel;
    private DrawerLayout drawerLayout;
    private NavigationView navigationView;
    private FloatingActionButton fab;
    private int currentViewId = R.id.navigation_schedule;
    private boolean appliedDynamicColor;
    private GoogleAuthManager authManager;
    private boolean syncReceiverRegistered = false;
    private boolean pendingStartupExactAlarmPrompt = false;

    private final BroadcastReceiver tasksSyncedReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (SyncEngine.ACTION_TASKS_SYNCED.equals(intent.getAction())) {
                refreshActiveFragment();
            }
        }
    };

    private final ActivityResultLauncher<IntentSenderRequest> authResolutionLauncher =
            registerForActivityResult(new ActivityResultContracts.StartIntentSenderForResult(), result ->
                    authManager.handleAuthorizationResolutionResult(
                            this,
                            result.getResultCode(),
                            result.getData(),
                            createOnboardingAuthCallback()
                    ));

    private final ActivityResultLauncher<String> exportLauncher = registerForActivityResult(
            new ActivityResultContracts.CreateDocument("text/csv"),
            uri -> {
                if (uri != null) {
                    final Context appContext = getApplicationContext();
                    viewModel.exportTasksToCsv(() -> appContext.getContentResolver().openOutputStream(uri));
                }
            });

    private final ActivityResultLauncher<String[]> importLauncher = registerForActivityResult(
            new ActivityResultContracts.OpenDocument(),
            uri -> {
                if (uri != null) {
                    showImportOptionsDialog(uri);
                }
            });

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        EdgeToEdgeHelper.enable(this);
        if (savedInstanceState != null && savedInstanceState.containsKey(STATE_SELECTED_DATE_MILLIS)) {
            DateManager.getInstance().setSelectedDateMillis(
                    savedInstanceState.getLong(STATE_SELECTED_DATE_MILLIS)
            );
        }
        super.onCreate(savedInstanceState);

        viewModel = new ViewModelProvider(this, MainViewModel.factory(this))
                .get(MainViewModel.class);
        appliedDynamicColor = viewModel.isDynamicColorEnabled();
        authManager = new GoogleAuthManager(this);
        setContentView(R.layout.activity_main);

        EdgeToEdgeHelper.applyStatusBarScrimHeight(findViewById(R.id.status_bar_scrim));
        EdgeToEdgeHelper.applySystemBarPadding(findViewById(R.id.nav_host_fragment), true, false, true, false);
        EdgeToEdgeHelper.applySystemBarPadding(findViewById(R.id.drawer_container), true, true, false, true);

        requestNotificationPermission();
        createNotificationChannel();
        viewModel.initializeExactAlarmState(AlarmHelper.canScheduleExactAlarms(this));
        if (savedInstanceState == null) {
            viewModel.onInitialStartup(BuildConfig.VERSION_CODE);
        }

        MaterialToolbar toolbar = findViewById(R.id.toolbar_main);
        EdgeToEdgeHelper.applySystemBarPadding(toolbar, true, false, true, false);
        setSupportActionBar(toolbar);

        drawerLayout = findViewById(R.id.drawer_layout);
        ActionBarDrawerToggle toggle = new ActionBarDrawerToggle(
                this, drawerLayout, toolbar, R.string.navigation_drawer_open, R.string.navigation_drawer_close);
        drawerLayout.addDrawerListener(toggle);
        toggle.syncState();
        toolbar.setNavigationOnClickListener(v -> {
            if (drawerLayout.isDrawerOpen(GravityCompat.START)) {
                drawerLayout.closeDrawer(GravityCompat.START);
            } else {
                drawerLayout.openDrawer(GravityCompat.START);
            }
        });

        navigationView = findViewById(R.id.nav_drawer_view);

        navigationView.setNavigationItemSelectedListener(item -> {
            int itemId = item.getItemId();
            boolean isViewItem = false;
            if (isViewMenuItem(itemId)) {
                isViewItem = true;
                if (itemId != currentViewId) {
                    navigateToView(itemId);
                }
            } else if (itemId == R.id.nav_settings) {
                startActivity(new Intent(this, SettingsActivity.class));
            } else if (itemId == R.id.nav_about) {
                showAboutSheet();
            } else if (itemId == R.id.nav_sync_now) {
                triggerManualSyncFromUi(true);
            } else if (itemId == R.id.nav_export) {
                exportLauncher.launch("tasks.csv");
            } else if (itemId == R.id.nav_import) {
                importLauncher.launch(new String[]{"text/*", "application/octet-stream"});
            }
            drawerLayout.closeDrawers();
            return isViewItem;
        });

        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                if (drawerLayout.isDrawerOpen(GravityCompat.START)) {
                    drawerLayout.closeDrawer(GravityCompat.START);
                } else {
                    setEnabled(false);
                    getOnBackPressedDispatcher().onBackPressed();
                }
            }
        });

        fab = findViewById(R.id.fab_add_task);
        EdgeToEdgeHelper.applyBottomMargin(fab);
        fab.setOnClickListener(v -> {
            Intent intent = new Intent(MainActivity.this, AddTaskActivity.class);
            startActivity(intent);
        });

        registerBottomSheetResultListeners();

        if (savedInstanceState == null) {
            navigateToView(R.id.navigation_schedule);
            if (!viewModel.hasSeenSyncOnboarding()) {
                showSyncOnboardingSheet();
            } else {
                maybeShowStartupExactAlarmPrompt();
            }
        } else {
            currentViewId = savedInstanceState.getInt(STATE_CURRENT_VIEW_ID, R.id.navigation_schedule);
            navigationView.setCheckedItem(currentViewId);
        }

        updateDrawerSyncVisibility(viewModel.isGoogleDriveMode());
        observeViewModel();
        observeManualSyncStatus();
        applyThemeColor();
    }

    public boolean triggerManualSyncFromUi(boolean showStartToast) {
        return viewModel.requestManualSync(isNetworkAvailable(), showStartToast);
    }

    private boolean isNetworkAvailable() {
        ConnectivityManager cm = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
        if (cm == null) {
            return false;
        }
        Network activeNetwork = cm.getActiveNetwork();
        if (activeNetwork == null) {
            return false;
        }
        NetworkCapabilities caps = cm.getNetworkCapabilities(activeNetwork);
        return caps != null && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET);
    }

    private void observeManualSyncStatus() {
        WorkManager.getInstance(this)
                .getWorkInfosForUniqueWorkLiveData(SyncScheduler.UNIQUE_MANUAL_SYNC)
                .observe(this, workInfos -> viewModel.onManualSyncWorkInfosChanged(workInfos));
    }

    private void observeViewModel() {
        viewModel.getUiEvent().observe(this, event -> {
            if (event == null) {
                return;
            }
            MainUiEvent content = event.getContentIfNotHandled();
            if (content == null || isFinishing() || isDestroyed()) {
                return;
            }
            handleUiEvent(content);
        });
    }

    private void handleUiEvent(@NonNull MainUiEvent event) {
        if (event instanceof MainUiEvent.ExportCompleted) {
            showSnackbar(getString(R.string.export_completed), Snackbar.LENGTH_SHORT);
        } else if (event instanceof MainUiEvent.ExportFailed) {
            showSnackbar(getString(R.string.export_error), Snackbar.LENGTH_LONG);
        } else if (event instanceof MainUiEvent.ImportCompleted ic) {
            String msg = getResources().getQuantityString(
                    R.plurals.import_completed, ic.importedCount(), ic.importedCount());
            if (ic.skippedCount() > 0) {
                msg += getResources().getQuantityString(
                        R.plurals.import_skipped_duplicates, ic.skippedCount(), ic.skippedCount());
            }
            showSnackbar(msg, Snackbar.LENGTH_LONG);
            refreshActiveFragment();
        } else if (event instanceof MainUiEvent.ImportFailed) {
            showSnackbar(getString(R.string.import_error), Snackbar.LENGTH_LONG);
        } else if (event instanceof MainUiEvent.TaskRestored) {
            refreshActiveFragment();
            showSnackbar(getString(R.string.task_restored_snackbar), Snackbar.LENGTH_SHORT);
        } else if (event instanceof MainUiEvent.ExactAlarmsGranted) {
            showSnackbar(getString(R.string.exact_alarms_granted_snackbar), Snackbar.LENGTH_SHORT);
        } else if (event instanceof MainUiEvent.SyncNoInternet) {
            showSnackbar(getString(R.string.sync_no_internet_toast), Snackbar.LENGTH_SHORT);
        } else if (event instanceof MainUiEvent.SyncStarted) {
            showSnackbar(getString(R.string.sync_started_toast), Snackbar.LENGTH_SHORT);
        } else if (event instanceof MainUiEvent.ManualSyncSucceeded) {
            refreshActiveFragment();
            showSyncSnackbar(getString(R.string.sync_completed_snackbar), false);
        } else if (event instanceof MainUiEvent.ManualSyncFailed failed) {
            String lastError = failed.errorDetail();
            String detail = (lastError != null && !lastError.isEmpty())
                    ? lastError
                    : getString(R.string.sync_no_internet_toast);
            showSyncSnackbar(getString(R.string.sync_failed_snackbar_format, detail), true);
        }
    }

    private void showSyncSnackbar(String message, boolean showSettingsAction) {
        if (showSettingsAction) {
            showSnackbar(
                    message,
                    Snackbar.LENGTH_LONG,
                    getString(R.string.menu_settings),
                    v -> startActivity(new Intent(this, SettingsActivity.class))
            );
        } else {
            showSnackbar(message, Snackbar.LENGTH_SHORT);
        }
    }

    private void showSnackbar(@NonNull CharSequence message, int duration) {
        showSnackbar(message, duration, null, null);
    }

    private void showSnackbar(
            @NonNull CharSequence message,
            int duration,
            @Nullable CharSequence actionLabel,
            @Nullable View.OnClickListener actionListener
    ) {
        View anchor = (fab != null && fab.getVisibility() == View.VISIBLE)
                ? fab
                : findViewById(R.id.nav_host_fragment);
        if (anchor == null) {
            Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
            return;
        }
        Snackbar snackbar = Snackbar.make(anchor, message, duration);
        if (fab != null && fab.getVisibility() == View.VISIBLE) {
            snackbar.setAnchorView(fab);
        }
        if (actionLabel != null && actionListener != null) {
            snackbar.setAction(actionLabel, actionListener);
        }
        snackbar.show();
    }

    private boolean showPendingDeleteUndoSnackbarIfNeeded() {
        UndoPromptInfo pending = viewModel.consumePendingDeleteUndo();
        if (pending == null) {
            return false;
        }
        int messageRes = pending.deletedWholeTask()
                ? R.string.task_deleted_snackbar
                : R.string.occurrence_deleted_snackbar;
        showSnackbar(
                getString(messageRes),
                Snackbar.LENGTH_LONG,
                getString(R.string.undo),
                v -> viewModel.undoLastDelete()
        );
        return true;
    }

    private void registerBottomSheetResultListeners() {
        getSupportFragmentManager().setFragmentResultListener(REQUEST_SYNC_ONBOARDING, this, (requestKey, result) -> {
            String choice = result.getString(SyncOnboardingBottomSheet.RESULT_CHOICE, "");
            if (SyncOnboardingBottomSheet.CHOICE_CONNECT_GOOGLE.equals(choice)) {
                authManager.startInteractiveSignIn(
                        MainActivity.this,
                        authResolutionLauncher,
                        createOnboardingAuthCallback()
                );
            } else if (SyncOnboardingBottomSheet.CHOICE_LOCAL_ONLY.equals(choice)) {
                updateDrawerSyncVisibility(viewModel.isGoogleDriveMode());
                if (!maybeShowStartupExactAlarmPrompt()) {
                    showSnackbar(
                            getString(R.string.sync_local_mode_selected_toast),
                            Snackbar.LENGTH_LONG,
                            getString(R.string.menu_settings),
                            v -> startActivity(new Intent(MainActivity.this, SettingsActivity.class))
                    );
                }
            }
        });

        getSupportFragmentManager().setFragmentResultListener(REQUEST_EXACT_ALARM_PROMPT, this, (requestKey, result) -> {
            String action = result.getString(ExactAlarmPermissionBottomSheet.RESULT_ACTION, "");
            if (ExactAlarmPermissionBottomSheet.ACTION_OPEN_SETTINGS.equals(action)) {
                if (!AlarmHelper.openExactAlarmSettings(MainActivity.this)) {
                    showSnackbar(
                            getString(R.string.exact_alarms_settings_unavailable),
                            Snackbar.LENGTH_LONG
                    );
                }
            }
        });

        getSupportFragmentManager().setFragmentResultListener(REQUEST_IMPORT_OPTIONS, this, (requestKey, result) -> {
            Uri uri = result.getParcelable(ImportOptionsBottomSheet.RESULT_URI, Uri.class);
            boolean replaceExisting = result.getBoolean(ImportOptionsBottomSheet.RESULT_REPLACE_EXISTING, false);
            if (uri != null) {
                final Context appContext = getApplicationContext();
                viewModel.importTasksFromCsv(
                        () -> appContext.getContentResolver().openInputStream(uri),
                        replaceExisting
                );
            }
        });
    }

    private void showSyncOnboardingSheet() {
        if (getSupportFragmentManager().findFragmentByTag("sync_onboarding") != null) {
            return;
        }
        SyncOnboardingBottomSheet.newInstance(REQUEST_SYNC_ONBOARDING)
                .show(getSupportFragmentManager(), "sync_onboarding");
    }

    private boolean maybeShowStartupExactAlarmPrompt() {
        if (isFinishing() || isDestroyed()) {
            return false;
        }
        if (!viewModel.canShowStartupExactAlarmPrompt(AlarmHelper.canScheduleExactAlarms(this))) {
            return false;
        }
        if (getSupportFragmentManager().findFragmentByTag("sync_onboarding") != null
                || getSupportFragmentManager().findFragmentByTag(TAG_EXACT_ALARM_PROMPT) != null) {
            return false;
        }
        if (getSupportFragmentManager().isStateSaved()) {
            pendingStartupExactAlarmPrompt = true;
            return false;
        }
        viewModel.markStartupExactAlarmPromptShown();
        ExactAlarmPermissionBottomSheet.newInstance(
                REQUEST_EXACT_ALARM_PROMPT,
                ExactAlarmPermissionBottomSheet.REASON_STARTUP
        ).show(getSupportFragmentManager(), TAG_EXACT_ALARM_PROMPT);
        return true;
    }

    private GoogleAuthManager.AuthCallback createOnboardingAuthCallback() {
        return new GoogleAuthManager.AuthCallback() {
            @Override
            public void onAuthSuccess(String email) {
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                updateDrawerSyncVisibility(viewModel.isGoogleDriveMode());
                viewModel.onOnboardingGoogleAuthSucceeded();
                if (!maybeShowStartupExactAlarmPrompt()) {
                    showSnackbar(
                            getString(R.string.sync_connected_toast_format, email),
                            Snackbar.LENGTH_SHORT
                    );
                }
            }

            @Override
            public void onAuthCancelled() {
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                updateDrawerSyncVisibility(viewModel.isGoogleDriveMode());
            }

            @Override
            public void onAuthError(String message) {
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                showSnackbar(
                        getString(R.string.sync_auth_error_toast_format, message != null ? message : ""),
                        Snackbar.LENGTH_LONG
                );
                updateDrawerSyncVisibility(viewModel.isGoogleDriveMode());
            }
        };
    }

    private void updateDrawerSyncVisibility(boolean googleDriveMode) {
        if (navigationView != null) {
            MenuItem syncItem = navigationView.getMenu().findItem(R.id.nav_sync_now);
            if (syncItem != null) {
                syncItem.setVisible(googleDriveMode);
            }
        }
    }

    private void refreshActiveFragment() {
        Fragment current = getSupportFragmentManager().findFragmentById(R.id.nav_host_fragment);
        if (current instanceof RefreshableView refreshable && current.isAdded()) {
            refreshable.refreshData();
        }
    }

    @Override
    protected void onStart() {
        super.onStart();
        if (!syncReceiverRegistered) {
            IntentFilter filter = new IntentFilter(SyncEngine.ACTION_TASKS_SYNCED);
            ContextCompat.registerReceiver(this, tasksSyncedReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED);
            syncReceiverRegistered = true;
        }
    }

    @Override
    protected void onStop() {
        if (syncReceiverRegistered) {
            unregisterReceiver(tasksSyncedReceiver);
            syncReceiverRegistered = false;
        }
        super.onStop();
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putInt(STATE_CURRENT_VIEW_ID, currentViewId);
        outState.putLong(STATE_SELECTED_DATE_MILLIS, DateManager.getInstance().getSelectedDateMillis());
    }

    private boolean isViewMenuItem(int itemId) {
        return itemId == R.id.navigation_schedule
                || itemId == R.id.navigation_day
                || itemId == R.id.navigation_week
                || itemId == R.id.navigation_month;
    }

    private Fragment createFragmentForView(int viewId) {
        if (viewId == R.id.navigation_schedule) {
            return new ScheduleFragment();
        } else if (viewId == R.id.navigation_day) {
            return new DayFragment();
        } else if (viewId == R.id.navigation_week) {
            return new WeekFragment();
        } else if (viewId == R.id.navigation_month) {
            return new MonthFragment();
        }
        return null;
    }

    public void navigateToView(int viewId) {
        Fragment selectedFragment = createFragmentForView(viewId);
        if (selectedFragment == null) {
            return;
        }
        currentViewId = viewId;
        if (navigationView != null) {
            navigationView.setCheckedItem(viewId);
        }
        setToolbarTitle(getString(R.string.app_name));
        getSupportFragmentManager().beginTransaction()
                .replace(R.id.nav_host_fragment, selectedFragment)
                .commit();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (viewModel.isDynamicColorEnabled() != appliedDynamicColor) {
            recreate();
            return;
        }
        updateDrawerSyncVisibility(viewModel.isGoogleDriveMode());
        applyThemeColor();

        boolean exactGranted = AlarmHelper.canScheduleExactAlarms(this);
        viewModel.onExactAlarmPermissionChecked(exactGranted);

        if (pendingStartupExactAlarmPrompt) {
            pendingStartupExactAlarmPrompt = false;
            maybeShowStartupExactAlarmPrompt();
        }

        boolean undoShown = showPendingDeleteUndoSnackbarIfNeeded();
        if (!undoShown && viewModel.consumeMissingExactAlarmWarning(exactGranted)) {
            showSnackbar(
                    getString(R.string.exact_alarms_missing_snackbar),
                    Snackbar.LENGTH_LONG,
                    getString(R.string.menu_settings),
                    v -> {
                        if (!AlarmHelper.openExactAlarmSettings(MainActivity.this)) {
                            showSnackbar(
                                    getString(R.string.exact_alarms_settings_unavailable),
                                    Snackbar.LENGTH_LONG
                            );
                        }
                    }
            );
        }

        viewModel.triggerAutoSyncOnResumeIfDue();
    }

    private void applyThemeColor() {
        int themeColor = viewModel.getAppTextColor(Color.GRAY);
        int onThemeColor = PreferencesManager.getContrastColor(themeColor);

        if (fab != null) {
            fab.setBackgroundTintList(ColorStateList.valueOf(themeColor));
            fab.setImageTintList(ColorStateList.valueOf(onThemeColor));
        }

        if (navigationView != null) {
            int onSurface = MaterialColors.getColor(
                    navigationView, com.google.android.material.R.attr.colorOnSurface, Color.GRAY);
            int inactiveColor = ColorUtils.setAlphaComponent(onSurface, 190);

            ColorStateList itemTintList = new ColorStateList(
                    new int[][]{
                            new int[]{android.R.attr.state_checked},
                            new int[]{-android.R.attr.state_checked}
                    },
                    new int[]{themeColor, inactiveColor}
            );
            navigationView.setItemIconTintList(itemTintList);
            navigationView.setItemTextColor(itemTintList);
            navigationView.setItemBackground(createDrawerItemBackground(themeColor));
        }
    }

    private Drawable createDrawerItemBackground(int themeColor) {
        float density = getResources().getDisplayMetrics().density;
        int horizontalInset = Math.round(12 * density);
        int verticalInset = Math.round(2 * density);
        float radius = 24 * density;

        GradientDrawable checkedPill = new GradientDrawable();
        checkedPill.setShape(GradientDrawable.RECTANGLE);
        checkedPill.setCornerRadius(radius);
        checkedPill.setColor(ColorUtils.setAlphaComponent(themeColor, 45));

        StateListDrawable stateList = new StateListDrawable();
        stateList.addState(new int[]{android.R.attr.state_checked}, checkedPill);
        stateList.addState(new int[]{}, new ColorDrawable(Color.TRANSPARENT));

        GradientDrawable rippleMask = new GradientDrawable();
        rippleMask.setShape(GradientDrawable.RECTANGLE);
        rippleMask.setCornerRadius(radius);
        rippleMask.setColor(Color.WHITE);

        RippleDrawable ripple = new RippleDrawable(
                ColorStateList.valueOf(ColorUtils.setAlphaComponent(themeColor, 40)),
                stateList,
                rippleMask);

        return new InsetDrawable(
                ripple, horizontalInset, verticalInset, horizontalInset, verticalInset);
    }

    private void requestNotificationPermission() {
        if (checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS}, 101);
        }
    }

    private void showImportOptionsDialog(@NonNull Uri uri) {
        if (getSupportFragmentManager().findFragmentByTag("import_options") != null) {
            return;
        }
        ImportOptionsBottomSheet.newInstance(REQUEST_IMPORT_OPTIONS, uri)
                .show(getSupportFragmentManager(), "import_options");
    }

    private void showAboutSheet() {
        if (isFinishing() || isDestroyed() || getSupportFragmentManager().isStateSaved()) {
            return;
        }
        if (getSupportFragmentManager().findFragmentByTag(TAG_ABOUT_SHEET) != null) {
            return;
        }
        AboutBottomSheet.newInstance().show(getSupportFragmentManager(), TAG_ABOUT_SHEET);
    }

    private void createNotificationChannel() {
        AlarmHelper.ensureNotificationChannel(this);
    }

    public void setMainUiVisible(boolean visible) {
        if (fab != null) {
            fab.setVisibility(visible ? View.VISIBLE : View.GONE);
        }
    }

    public void setToolbarTitle(String title) {
        if (getSupportActionBar() != null) {
            getSupportActionBar().setTitle(title);
        }
    }
}
