package app.mtkacz.reminder.ui;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.ProgressBar;
import android.widget.RadioButton;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.OnBackPressedCallback;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.IntentSenderRequest;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.ColorUtils;
import androidx.lifecycle.Observer;
import androidx.lifecycle.ViewModelProvider;
import androidx.work.WorkManager;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.color.DynamicColors;
import com.google.android.material.color.MaterialColors;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.materialswitch.MaterialSwitch;
import com.google.android.material.snackbar.Snackbar;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

import app.mtkacz.reminder.R;
import app.mtkacz.reminder.sync.CloudDataRepository.CloudPreviewResult;
import app.mtkacz.reminder.sync.DriveSyncClient;
import app.mtkacz.reminder.sync.GoogleAuthManager;
import app.mtkacz.reminder.sync.SyncScheduler;
import app.mtkacz.reminder.ui.SettingsViewModel.CloudPreviewStatus;
import app.mtkacz.reminder.ui.SettingsViewModel.CloudPreviewUiState;
import app.mtkacz.reminder.ui.SettingsViewModel.SettingsUiState;
import app.mtkacz.reminder.ui.SettingsViewModel.SyncNowAction;
import app.mtkacz.reminder.util.AlarmHelper;
import app.mtkacz.reminder.util.ColorPalette;
import app.mtkacz.reminder.util.EdgeToEdgeHelper;
import app.mtkacz.reminder.util.LocaleHelper;
import app.mtkacz.reminder.util.PickerHelper;
import app.mtkacz.reminder.util.ThemeHelper;

/**
 * Application settings screen allowing the user to configure default reminder time, Material 3
 * Dynamic Colors, custom accent color, 3-way theme mode ({@link ThemeHelper}), per-app language
 * ({@link LocaleHelper}), and optional Google Drive synchronization (account connection/disconnection,
 * auto-sync, Wi-Fi-only constraints, manual sync, and cloud data inspection/deletion).
 *
 * <p>Observes immutable {@link SettingsUiState} and {@link CloudPreviewUiState} streams from
 * {@link SettingsViewModel}.
 */
public class SettingsActivity extends AppCompatActivity {

    private static final String REQUEST_APP_COLOR = "request_app_color";
    private static final String REQUEST_APP_LANGUAGE = "request_app_language";
    private static final String REQUEST_APP_THEME = "request_app_theme";

    private SettingsViewModel viewModel;
    private GoogleAuthManager authManager;
    private TextView textTimeValue, textThemeValue, textColorValue, textLanguageValue, textExactAlarmsStatus;
    private View viewColorPreview, layoutTextColor;
    private MaterialSwitch switchDynamicColor;

    // Account & Sync views
    private View layoutSyncAccount, layoutSyncGoogleOptions, layoutAutoSync, layoutSyncWifiOnly, layoutSyncNow;
    private View dividerCloudPreview, layoutCloudPreview;
    private TextView textSyncAccountTitle, textSyncAccountSubtitle, textSyncAccountAction, textSyncStatus;
    private MaterialSwitch switchAutoSync, switchSyncWifiOnly;
    private ProgressBar progressSync;
    private final DateTimeFormatter syncTimeFormat =
            DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm", Locale.getDefault());

    private final ActivityResultLauncher<IntentSenderRequest> authResolutionLauncher =
            registerForActivityResult(
                    new ActivityResultContracts.StartIntentSenderForResult(),
                    result -> authManager.handleAuthorizationResolutionResult(
                            this,
                            result.getResultCode(),
                            result.getData(),
                            createAuthCallback()
                    ));

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        EdgeToEdgeHelper.enable(this);
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_settings);

        viewModel = new ViewModelProvider(this, SettingsViewModel.factory(this))
                .get(SettingsViewModel.class);
        authManager = new GoogleAuthManager(this);

        EdgeToEdgeHelper.applyStatusBarScrimHeight(findViewById(R.id.status_bar_scrim));
        MaterialToolbar toolbar = findViewById(R.id.toolbar_settings);
        EdgeToEdgeHelper.applySystemBarPadding(toolbar, true, false, true, false);
        EdgeToEdgeHelper.applySystemBarPadding(findViewById(R.id.scroll_settings), true, false, true, true);

        setSupportActionBar(toolbar);
        if (getSupportActionBar() != null) {
            getSupportActionBar().setDisplayHomeAsUpEnabled(true);
        }
        toolbar.setNavigationOnClickListener(v -> getOnBackPressedDispatcher().onBackPressed());

        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                finish();
            }
        });

        textTimeValue = findViewById(R.id.text_default_time_value);
        textThemeValue = findViewById(R.id.text_theme_value);
        textColorValue = findViewById(R.id.text_color_value);
        textLanguageValue = findViewById(R.id.text_language_value);
        textExactAlarmsStatus = findViewById(R.id.text_exact_alarms_status);
        viewColorPreview = findViewById(R.id.view_color_preview);
        layoutTextColor = findViewById(R.id.layout_text_color);
        switchDynamicColor = findViewById(R.id.switch_dynamic_color);
        View layoutDynamicColor = findViewById(R.id.layout_dynamic_color);
        View dividerDynamicColor = findViewById(R.id.divider_dynamic_color);

        layoutSyncAccount = findViewById(R.id.layout_sync_account);
        layoutSyncGoogleOptions = findViewById(R.id.layout_sync_google_options);
        layoutAutoSync = findViewById(R.id.layout_auto_sync);
        layoutSyncWifiOnly = findViewById(R.id.layout_sync_wifi_only);
        layoutSyncNow = findViewById(R.id.layout_sync_now);
        dividerCloudPreview = findViewById(R.id.divider_cloud_preview);
        layoutCloudPreview = findViewById(R.id.layout_cloud_preview);
        textSyncAccountTitle = findViewById(R.id.text_sync_account_title);
        textSyncAccountSubtitle = findViewById(R.id.text_sync_account_subtitle);
        textSyncAccountAction = findViewById(R.id.text_sync_account_action);
        textSyncStatus = findViewById(R.id.text_sync_status);
        switchAutoSync = findViewById(R.id.switch_auto_sync);
        switchSyncWifiOnly = findViewById(R.id.switch_sync_wifi_only);
        progressSync = findViewById(R.id.progress_sync);

        getSupportFragmentManager().setFragmentResultListener(REQUEST_APP_COLOR, this, (requestKey, result) -> {
            int chosenColor = result.getInt(ColorPickerBottomSheet.RESULT_COLOR, Color.GRAY);
            viewModel.setAppTextColor(chosenColor);
        });

        getSupportFragmentManager().setFragmentResultListener(REQUEST_APP_THEME, this, (requestKey, result) -> {
            int position = result.getInt(ListPickerBottomSheet.RESULT_POSITION, -1);
            String chosenMode = viewModel.selectThemeByPosition(position);
            if (chosenMode != null) {
                ThemeHelper.applyThemeMode(this, chosenMode);
            }
        });

        getSupportFragmentManager().setFragmentResultListener(REQUEST_APP_LANGUAGE, this, (requestKey, result) -> {
            int position = result.getInt(ListPickerBottomSheet.RESULT_POSITION, -1);
            String chosenTag = SettingsViewModel.languageTagForPickerPosition(position);
            if (chosenTag != null && !chosenTag.equals(LocaleHelper.getSelectedLanguageTag())) {
                LocaleHelper.setAppLanguage(chosenTag);
                viewModel.refreshUiState();
            }
        });

        if (DynamicColors.isDynamicColorAvailable()) {
            layoutDynamicColor.setOnClickListener(v -> switchDynamicColor.toggle());
            switchDynamicColor.setOnCheckedChangeListener((buttonView, isChecked) -> {
                if (viewModel.setDynamicColorEnabled(isChecked)) {
                    recreate();
                }
            });
        } else {
            layoutDynamicColor.setVisibility(View.GONE);
            dividerDynamicColor.setVisibility(View.GONE);
        }

        findViewById(R.id.layout_default_time).setOnClickListener(v -> showTimePicker());
        findViewById(R.id.layout_theme_mode).setOnClickListener(v -> showThemePicker());
        layoutTextColor.setOnClickListener(v -> showColorPicker());
        findViewById(R.id.layout_language).setOnClickListener(v -> showLanguagePicker());
        findViewById(R.id.layout_exact_alarms).setOnClickListener(v -> {
            if (!AlarmHelper.openExactAlarmSettings(this)) {
                showSnackbar(getString(R.string.exact_alarms_settings_unavailable), Snackbar.LENGTH_LONG);
            }
        });
        findViewById(R.id.layout_scheduled_alarms).setOnClickListener(v ->
                startActivity(new Intent(this, ScheduledAlarmsActivity.class)));
        layoutCloudPreview.setOnClickListener(v -> showCloudDataPreviewDialog());

        setupSyncSection();
        observeViewModel();
        viewModel.initializeExactAlarmState(AlarmHelper.canScheduleExactAlarms(this));
        viewModel.refreshUiState();
    }

    @Override
    protected void onResume() {
        super.onResume();
        viewModel.onExactAlarmPermissionChecked(AlarmHelper.canScheduleExactAlarms(this));
        updateExactAlarmStatusUI();
        viewModel.refreshUiState();
    }

    private void observeViewModel() {
        viewModel.getUiState().observe(this, this::renderUiState);

        viewModel.getAccountDisconnectedEvent().observe(this, event -> {
            if (event != null && event.getContentIfNotHandled() != null && !isFinishing() && !isDestroyed()) {
                showSnackbar(getString(R.string.sync_disconnected_toast), Snackbar.LENGTH_SHORT);
            }
        });

        viewModel.getCloudDataDeletedEvent().observe(this, event -> {
            if (event != null && event.getContentIfNotHandled() != null && !isFinishing() && !isDestroyed()) {
                Toast.makeText(this, R.string.cloud_data_deleted_toast, Toast.LENGTH_SHORT).show();
            }
        });

        viewModel.getExactAlarmGrantedSnackbarEvent().observe(this, event -> {
            if (event != null && event.getContentIfNotHandled() != null && !isFinishing() && !isDestroyed()) {
                showSnackbar(getString(R.string.exact_alarms_granted_snackbar), Snackbar.LENGTH_SHORT);
            }
        });
    }

    private void setupSyncSection() {
        layoutSyncAccount.setOnClickListener(v -> {
            SettingsUiState state = viewModel.getUiState().getValue();
            if (state != null && state.isGoogleDriveMode()) {
                showDisconnectDialog(state.appTextColor());
            } else {
                startGoogleConnectFlow();
            }
        });

        layoutAutoSync.setOnClickListener(v -> switchAutoSync.toggle());
        switchAutoSync.setOnCheckedChangeListener((buttonView, isChecked) ->
                viewModel.setAutoSyncEnabled(isChecked));

        layoutSyncWifiOnly.setOnClickListener(v -> switchSyncWifiOnly.toggle());
        switchSyncWifiOnly.setOnCheckedChangeListener((buttonView, isChecked) ->
                viewModel.setSyncWifiOnly(isChecked));

        layoutSyncNow.setOnClickListener(v -> {
            SyncNowAction action = viewModel.onSyncNowClicked();
            if (action == SyncNowAction.REQUIRE_REAUTH) {
                startGoogleConnectFlow();
            } else if (action == SyncNowAction.STARTED_SYNC) {
                showSnackbar(getString(R.string.sync_started_toast), Snackbar.LENGTH_SHORT);
            }
        });

        WorkManager.getInstance(this)
                .getWorkInfosByTagLiveData(SyncScheduler.TAG_SYNC_WORK)
                .observe(this, workInfos -> viewModel.onSyncWorkInfosChanged(workInfos));
    }

    private void startGoogleConnectFlow() {
        authManager.startInteractiveSignIn(this, authResolutionLauncher, createAuthCallback());
    }

    private GoogleAuthManager.AuthCallback createAuthCallback() {
        return new GoogleAuthManager.AuthCallback() {
            @Override
            public void onAuthSuccess(String email) {
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                showSnackbar(getString(R.string.sync_connected_toast_format, email), Snackbar.LENGTH_SHORT);
                viewModel.onGoogleAuthSucceeded();
            }

            @Override
            public void onAuthCancelled() {
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                viewModel.onGoogleAuthCompletedOrFailed();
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
                viewModel.onGoogleAuthCompletedOrFailed();
            }
        };
    }

    private void showDisconnectDialog(int themeColor) {
        View dialogView = LayoutInflater.from(this).inflate(R.layout.dialog_disconnect_google, null);
        AlertDialog dialog = new MaterialAlertDialogBuilder(this)
                .setView(dialogView)
                .create();

        RadioButton radioKeep = dialogView.findViewById(R.id.radio_disconnect_keep_local);
        RadioButton radioDelete = dialogView.findViewById(R.id.radio_disconnect_delete_local);
        View layoutKeep = dialogView.findViewById(R.id.layout_disconnect_keep_local);
        View layoutDelete = dialogView.findViewById(R.id.layout_disconnect_delete_local);
        Button btnCancel = dialogView.findViewById(R.id.btn_dialog_cancel);
        Button btnOk = dialogView.findViewById(R.id.btn_dialog_ok);

        ColorStateList colorStateList = ColorStateList.valueOf(themeColor);
        radioKeep.setButtonTintList(colorStateList);
        radioDelete.setButtonTintList(colorStateList);
        btnCancel.setTextColor(themeColor);
        btnOk.setTextColor(themeColor);

        final boolean[] deleteLocalTasks = {false};
        layoutKeep.setOnClickListener(v -> {
            deleteLocalTasks[0] = false;
            radioKeep.setChecked(true);
            radioDelete.setChecked(false);
        });
        layoutDelete.setOnClickListener(v -> {
            deleteLocalTasks[0] = true;
            radioKeep.setChecked(false);
            radioDelete.setChecked(true);
        });

        btnCancel.setOnClickListener(v -> dialog.dismiss());
        btnOk.setOnClickListener(v -> {
            viewModel.disconnectGoogleAccount(deleteLocalTasks[0]);
            dialog.dismiss();
        });

        dialog.show();
    }

    private void showSnackbar(@NonNull CharSequence message, int duration) {
        View root = findViewById(R.id.scroll_settings);
        if (root == null) {
            Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
            return;
        }
        Snackbar.make(root, message, duration).show();
    }

    private void renderUiState(@NonNull SettingsUiState state) {
        textTimeValue.setText(String.format(Locale.getDefault(), "%02d:%02d",
                state.defaultHour(), state.defaultMinute()));

        if (DynamicColors.isDynamicColorAvailable()
                && switchDynamicColor.isChecked() != state.dynamicColorEnabled()) {
            switchDynamicColor.setChecked(state.dynamicColorEnabled());
        }

        int color = state.appTextColor();
        boolean dynamicEnabled = state.dynamicColorEnabled();

        int onSurface = MaterialColors.getColor(
                viewColorPreview, com.google.android.material.R.attr.colorOnSurface, Color.GRAY);
        GradientDrawable dotDrawable = new GradientDrawable();
        dotDrawable.setShape(GradientDrawable.OVAL);
        dotDrawable.setColor(color);
        dotDrawable.setStroke(Math.round(getResources().getDisplayMetrics().density),
                ColorUtils.setAlphaComponent(onSurface, 45));
        viewColorPreview.setBackground(dotDrawable);

        if (dynamicEnabled) {
            textColorValue.setText(R.string.color_dynamic_system);
            layoutTextColor.setEnabled(false);
            layoutTextColor.setAlpha(0.5f);
        } else {
            textColorValue.setText(ColorPalette.getAppAccentColorName(this, state.savedAppTextColor()));
            layoutTextColor.setEnabled(true);
            layoutTextColor.setAlpha(1.0f);
        }

        textThemeValue.setText(ThemeHelper.getCurrentThemeDisplayLabel(this, state.themeMode()));
        textLanguageValue.setText(LocaleHelper.getCurrentLanguageDisplayLabel(this));

        ColorStateList iconTint = ColorStateList.valueOf(color);
        for (int id : new int[]{
                R.id.icon_default_time,
                R.id.icon_theme_mode,
                R.id.icon_dynamic_color,
                R.id.icon_text_color,
                R.id.icon_language,
                R.id.icon_exact_alarms,
                R.id.icon_scheduled_alarms,
                R.id.icon_cloud_preview,
                R.id.icon_sync_account,
                R.id.icon_auto_sync,
                R.id.icon_sync_wifi_only,
                R.id.icon_sync_now
        }) {
            ImageView icon = findViewById(id);
            if (icon != null) {
                icon.setImageTintList(iconTint);
            }
        }
        if (textSyncAccountAction != null) {
            textSyncAccountAction.setTextColor(color);
        }

        updateExactAlarmStatusUI();
        updateSyncStatusUI(state);
    }

    private void updateExactAlarmStatusUI() {
        if (textExactAlarmsStatus == null) {
            return;
        }
        boolean allowed = AlarmHelper.canScheduleExactAlarms(this);
        textExactAlarmsStatus.setText(allowed
                ? R.string.exact_alarms_status_allowed
                : R.string.exact_alarms_status_denied);
        int colorAttr = allowed
                ? com.google.android.material.R.attr.colorOnSurfaceVariant
                : androidx.appcompat.R.attr.colorError;
        textExactAlarmsStatus.setTextColor(
                MaterialColors.getColor(textExactAlarmsStatus, colorAttr, Color.GRAY));
    }

    private void updateSyncStatusUI(@NonNull SettingsUiState state) {
        boolean googleMode = state.isGoogleDriveMode();
        if (dividerCloudPreview != null && layoutCloudPreview != null) {
            int previewVisibility = googleMode ? View.VISIBLE : View.GONE;
            dividerCloudPreview.setVisibility(previewVisibility);
            layoutCloudPreview.setVisibility(previewVisibility);
        }
        if (googleMode) {
            String email = state.googleAccountEmail();
            String accountTitle = (email != null && email.contains("@"))
                    ? email
                    : getString(R.string.google_account_fallback_name);
            textSyncAccountTitle.setText(accountTitle);
            textSyncAccountSubtitle.setText(R.string.sync_account_connected_subtitle);
            textSyncAccountAction.setText(R.string.sync_action_disconnect);
            layoutSyncGoogleOptions.setVisibility(View.VISIBLE);

            if (switchAutoSync.isChecked() != state.autoSyncEnabled()) {
                switchAutoSync.setChecked(state.autoSyncEnabled());
            }
            if (switchSyncWifiOnly.isChecked() != state.syncWifiOnly()) {
                switchSyncWifiOnly.setChecked(state.syncWifiOnly());
            }

            if (state.isSyncRunning()) {
                progressSync.setVisibility(View.VISIBLE);
                textSyncStatus.setText(R.string.sync_status_in_progress);
            } else {
                progressSync.setVisibility(View.GONE);
                String error = state.lastSyncError();
                long lastSync = state.lastSyncTime();
                if (error != null && !error.isEmpty()) {
                    textSyncStatus.setText(getString(R.string.sync_status_error_format, error));
                } else if (lastSync > 0) {
                    String formattedTime = syncTimeFormat.format(
                            Instant.ofEpochMilli(lastSync).atZone(ZoneId.systemDefault()));
                    textSyncStatus.setText(getString(R.string.sync_status_last_sync_format, formattedTime));
                } else {
                    textSyncStatus.setText(R.string.sync_status_never);
                }
            }
        } else {
            textSyncAccountTitle.setText(R.string.sync_account_local_title);
            textSyncAccountSubtitle.setText(R.string.sync_account_local_subtitle);
            textSyncAccountAction.setText(R.string.sync_action_connect);
            layoutSyncGoogleOptions.setVisibility(View.GONE);
        }
    }

    private void showCloudDataPreviewDialog() {
        View dialogView = LayoutInflater.from(this).inflate(R.layout.dialog_cloud_data_preview, null);
        AlertDialog dialog = new MaterialAlertDialogBuilder(this)
                .setView(dialogView)
                .create();

        View layoutLoading = dialogView.findViewById(R.id.layout_cloud_loading);
        TextView textStatus = dialogView.findViewById(R.id.text_cloud_status_message);
        View layoutContent = dialogView.findViewById(R.id.layout_cloud_content);
        TextView textMeta = dialogView.findViewById(R.id.text_cloud_meta);
        TextView textJson = dialogView.findViewById(R.id.text_cloud_json);
        Button btnRefresh = dialogView.findViewById(R.id.btn_cloud_refresh);
        Button btnCopy = dialogView.findViewById(R.id.btn_cloud_copy);
        Button btnDelete = dialogView.findViewById(R.id.btn_cloud_delete);
        Button btnClose = dialogView.findViewById(R.id.btn_cloud_close);

        SettingsUiState uiState = viewModel.getUiState().getValue();
        int themeColor = uiState != null ? uiState.appTextColor() : Color.GRAY;
        btnRefresh.setTextColor(themeColor);
        btnCopy.setTextColor(themeColor);
        btnClose.setTextColor(themeColor);

        final String[] latestJson = {null};
        final Observer<CloudPreviewUiState> previewObserver = previewState -> {
            if (isFinishing() || isDestroyed() || !dialog.isShowing() || previewState == null) {
                return;
            }
            CloudPreviewStatus status = previewState.status();
            if (status == CloudPreviewStatus.LOADING) {
                layoutLoading.setVisibility(View.VISIBLE);
                textStatus.setVisibility(View.GONE);
                layoutContent.setVisibility(View.GONE);
                btnCopy.setEnabled(false);
                btnDelete.setEnabled(false);
                btnRefresh.setEnabled(false);
                latestJson[0] = null;
            } else if (status == CloudPreviewStatus.EMPTY) {
                layoutLoading.setVisibility(View.GONE);
                layoutContent.setVisibility(View.GONE);
                textStatus.setText(R.string.cloud_data_preview_empty);
                textStatus.setVisibility(View.VISIBLE);
                btnCopy.setEnabled(false);
                btnDelete.setEnabled(false);
                btnRefresh.setEnabled(true);
                latestJson[0] = null;
            } else if (status == CloudPreviewStatus.CONTENT && previewState.data() != null) {
                CloudPreviewResult data = previewState.data();
                layoutLoading.setVisibility(View.GONE);
                textStatus.setVisibility(View.GONE);
                layoutContent.setVisibility(View.VISIBLE);
                String activeText = getResources().getQuantityString(
                        R.plurals.cloud_data_tasks_active, data.activeCount(), data.activeCount());
                String deletedText = getResources().getQuantityString(
                        R.plurals.cloud_data_tasks_deleted, data.deletedCount(), data.deletedCount());
                textMeta.setText(getString(
                        R.string.cloud_data_preview_meta_format,
                        data.fileName(),
                        data.fileId(),
                        data.headRevisionId(),
                        data.modifiedTime(),
                        activeText,
                        deletedText
                ));
                textJson.setText(data.prettyJson());
                latestJson[0] = data.prettyJson();
                btnCopy.setEnabled(true);
                btnDelete.setEnabled(true);
                btnRefresh.setEnabled(true);
            } else if (status == CloudPreviewStatus.ERROR) {
                layoutLoading.setVisibility(View.GONE);
                layoutContent.setVisibility(View.GONE);
                int formatRes = previewState.isDeleteError()
                        ? R.string.cloud_data_delete_error_format
                        : R.string.cloud_data_preview_error_format;
                String msg = previewState.errorMessage() != null ? previewState.errorMessage() : "";
                textStatus.setText(getString(formatRes, msg));
                textStatus.setVisibility(View.VISIBLE);
                btnCopy.setEnabled(false);
                btnDelete.setEnabled(false);
                btnRefresh.setEnabled(true);
                latestJson[0] = null;
            }
        };

        viewModel.getCloudPreviewState().observe(this, previewObserver);
        dialog.setOnDismissListener(d -> viewModel.getCloudPreviewState().removeObserver(previewObserver));

        btnRefresh.setOnClickListener(v -> viewModel.loadCloudPreview());
        btnCopy.setOnClickListener(v -> {
            if (latestJson[0] == null) {
                return;
            }
            ClipboardManager clipboard = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            if (clipboard != null) {
                clipboard.setPrimaryClip(ClipData.newPlainText(DriveSyncClient.SYNC_FILE_NAME, latestJson[0]));
                Toast.makeText(this, R.string.cloud_data_preview_copied_toast, Toast.LENGTH_SHORT).show();
            }
        });
        btnDelete.setOnClickListener(v -> new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.cloud_data_delete_confirm_title)
                .setMessage(R.string.cloud_data_delete_confirm_message)
                .setPositiveButton(R.string.cloud_data_delete_confirm_action, (d, which) -> viewModel.deleteCloudData())
                .setNegativeButton(R.string.cancel, null)
                .show());
        btnClose.setOnClickListener(v -> dialog.dismiss());

        dialog.show();
        viewModel.loadCloudPreview();
    }

    private void showTimePicker() {
        SettingsUiState state = viewModel.getUiState().getValue();
        int defaultHour = state != null ? state.defaultHour() : 9;
        int defaultMinute = state != null ? state.defaultMinute() : 0;
        PickerHelper.showTimePicker(
                this,
                getSupportFragmentManager(),
                "default_time_picker",
                R.string.select_time,
                defaultHour,
                defaultMinute,
                (hourOfDay, minute) -> viewModel.setDefaultTime(hourOfDay, minute));
    }

    private void showColorPicker() {
        if (getSupportFragmentManager().findFragmentByTag("app_color_picker") != null) {
            return;
        }
        SettingsUiState state = viewModel.getUiState().getValue();
        int currentSaved = state != null ? state.savedAppTextColor() : Color.GRAY;
        ColorPalette.PaletteData palette = ColorPalette.getAppAccentColors(this);
        ColorPickerBottomSheet.newInstance(
                REQUEST_APP_COLOR,
                getString(R.string.select_app_text_color),
                palette.colors,
                palette.names,
                currentSaved,
                Color.GRAY,
                getString(R.string.color_grey_default),
                getString(R.string.color_default_app_subtitle)
        ).show(getSupportFragmentManager(), "app_color_picker");
    }

    private void showThemePicker() {
        if (getSupportFragmentManager().findFragmentByTag("theme_picker") != null) {
            return;
        }
        SettingsUiState state = viewModel.getUiState().getValue();
        String currentMode = state != null ? state.themeMode() : ThemeHelper.THEME_SYSTEM;
        String[] labels = {
                getString(R.string.theme_system_default),
                getString(R.string.theme_light),
                getString(R.string.theme_dark)
        };
        int[] icons = {
                ThemeHelper.THEME_SYSTEM.equals(currentMode) ? R.drawable.ic_check : R.drawable.ic_dark_mode,
                ThemeHelper.THEME_LIGHT.equals(currentMode) ? R.drawable.ic_check : R.drawable.ic_dark_mode,
                ThemeHelper.THEME_DARK.equals(currentMode) ? R.drawable.ic_check : R.drawable.ic_dark_mode
        };

        ListPickerBottomSheet.newInstance(
                REQUEST_APP_THEME,
                getString(R.string.select_app_theme),
                labels,
                icons
        ).show(getSupportFragmentManager(), "theme_picker");
    }

    private void showLanguagePicker() {
        if (getSupportFragmentManager().findFragmentByTag("language_picker") != null) {
            return;
        }
        String currentTag = LocaleHelper.getSelectedLanguageTag();
        String[] labels = {
                getString(R.string.language_system_default),
                getString(R.string.language_german),
                getString(R.string.language_english),
                getString(R.string.language_spanish),
                getString(R.string.language_french),
                getString(R.string.language_polish)
        };
        int[] icons = {
                LocaleHelper.LANG_SYSTEM.equals(currentTag) ? R.drawable.ic_check : R.drawable.ic_language,
                LocaleHelper.LANG_GERMAN.equals(currentTag) ? R.drawable.ic_check : R.drawable.ic_language,
                LocaleHelper.LANG_ENGLISH.equals(currentTag) ? R.drawable.ic_check : R.drawable.ic_language,
                LocaleHelper.LANG_SPANISH.equals(currentTag) ? R.drawable.ic_check : R.drawable.ic_language,
                LocaleHelper.LANG_FRENCH.equals(currentTag) ? R.drawable.ic_check : R.drawable.ic_language,
                LocaleHelper.LANG_POLISH.equals(currentTag) ? R.drawable.ic_check : R.drawable.ic_language
        };

        ListPickerBottomSheet.newInstance(
                REQUEST_APP_LANGUAGE,
                getString(R.string.select_app_language),
                labels,
                icons
        ).show(getSupportFragmentManager(), "language_picker");
    }
}
