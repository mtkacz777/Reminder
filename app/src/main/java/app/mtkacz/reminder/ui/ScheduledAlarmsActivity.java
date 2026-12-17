package app.mtkacz.reminder.ui;

import android.content.res.ColorStateList;
import android.graphics.Color;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.activity.OnBackPressedCallback;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.lifecycle.ViewModelProvider;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.ListAdapter;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.snackbar.Snackbar;

import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;

import app.mtkacz.reminder.R;
import app.mtkacz.reminder.ui.ScheduledAlarmsViewModel.AlarmInfo;
import app.mtkacz.reminder.util.AlarmHelper;
import app.mtkacz.reminder.util.EdgeToEdgeHelper;
import app.mtkacz.reminder.util.PreferencesManager;

/**
 * Diagnostic and overview activity listing all upcoming main and early notification triggers
 * computed by {@link ScheduledAlarmsViewModel}, along with a warning banner and shortcut to system
 * settings when exact alarm permission ({@code SCHEDULE_EXACT_ALARM}) is not granted.
 */
public class ScheduledAlarmsActivity extends AppCompatActivity {

    private View layoutContent;
    private View cardExactAlarmWarning;
    private RecyclerView recyclerView;
    private TextView emptyText;
    private AlarmsAdapter alarmsAdapter;
    private ScheduledAlarmsViewModel viewModel;
    private final DateTimeFormatter dateTimeFormat =
            DateTimeFormatter.ofPattern("EEEE, d MMMM HH:mm", Locale.getDefault());

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        EdgeToEdgeHelper.enable(this);
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_scheduled_alarms);

        viewModel = new ViewModelProvider(this, ScheduledAlarmsViewModel.factory(this))
                .get(ScheduledAlarmsViewModel.class);

        EdgeToEdgeHelper.applyStatusBarScrimHeight(findViewById(R.id.status_bar_scrim));

        MaterialToolbar toolbar = findViewById(R.id.toolbar_scheduled_alarms);
        EdgeToEdgeHelper.applySystemBarPadding(toolbar, true, false, true, false);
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

        layoutContent = findViewById(R.id.layout_scheduled_alarms_content);
        EdgeToEdgeHelper.applySystemBarPadding(layoutContent, true, false, true, false);

        cardExactAlarmWarning = findViewById(R.id.card_exact_alarm_warning);
        MaterialButton btnAllowExactAlarms = findViewById(R.id.btn_allow_exact_alarms);
        btnAllowExactAlarms.setOnClickListener(v -> {
            if (!AlarmHelper.openExactAlarmSettings(this)) {
                Snackbar.make(layoutContent, R.string.exact_alarms_settings_unavailable, Snackbar.LENGTH_LONG).show();
            }
        });

        recyclerView = findViewById(R.id.recycler_scheduled_alarms);
        EdgeToEdgeHelper.applySystemBarPadding(recyclerView, false, false, false, true);
        emptyText = findViewById(R.id.text_no_alarms);
        recyclerView.setLayoutManager(new LinearLayoutManager(this));

        int appTextColor = new PreferencesManager(this).getAppTextColor(Color.GRAY);
        alarmsAdapter = new AlarmsAdapter(appTextColor);
        recyclerView.setAdapter(alarmsAdapter);

        observeViewModel();
        viewModel.initializeExactAlarmState(AlarmHelper.canScheduleExactAlarms(this));
        viewModel.loadScheduledAlarms(
                getString(R.string.alarm_type_main),
                getString(R.string.alarm_type_early)
        );
    }

    @Override
    protected void onResume() {
        super.onResume();
        viewModel.onExactAlarmPermissionChecked(AlarmHelper.canScheduleExactAlarms(this));
    }

    private void observeViewModel() {
        viewModel.getAlarms().observe(this, this::renderAlarms);
        viewModel.getExactAlarmGranted().observe(this, this::updateExactAlarmWarningUI);
        viewModel.getExactAlarmGrantedSnackbarEvent().observe(this, event -> {
            if (event != null && event.getContentIfNotHandled() != null) {
                Snackbar.make(layoutContent, R.string.exact_alarms_granted_snackbar, Snackbar.LENGTH_SHORT).show();
            }
        });
    }

    private void renderAlarms(@NonNull List<AlarmInfo> alarms) {
        if (alarms.isEmpty()) {
            emptyText.setVisibility(View.VISIBLE);
            recyclerView.setVisibility(View.GONE);
        } else {
            emptyText.setVisibility(View.GONE);
            recyclerView.setVisibility(View.VISIBLE);
        }
        alarmsAdapter.submitList(alarms);
    }

    private void updateExactAlarmWarningUI(boolean exactGranted) {
        if (cardExactAlarmWarning != null) {
            cardExactAlarmWarning.setVisibility(exactGranted ? View.GONE : View.VISIBLE);
        }
    }

    private class AlarmsAdapter extends ListAdapter<AlarmInfo, AlarmViewHolder> {

        private static final DiffUtil.ItemCallback<AlarmInfo> DIFF_CALLBACK =
                new DiffUtil.ItemCallback<>() {
                    @Override
                    public boolean areItemsTheSame(@NonNull AlarmInfo oldItem, @NonNull AlarmInfo newItem) {
                        return oldItem.time() == newItem.time()
                                && oldItem.title().equals(newItem.title())
                                && oldItem.type().equals(newItem.type());
                    }

                    @Override
                    public boolean areContentsTheSame(@NonNull AlarmInfo oldItem, @NonNull AlarmInfo newItem) {
                        return oldItem.equals(newItem);
                    }
                };

        private final int appTextColor;
        private final ColorStateList iconTint;

        AlarmsAdapter(int appTextColor) {
            super(DIFF_CALLBACK);
            this.appTextColor = appTextColor;
            this.iconTint = ColorStateList.valueOf(appTextColor);
        }

        @NonNull
        @Override
        public AlarmViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            return new AlarmViewHolder(
                    LayoutInflater.from(parent.getContext())
                            .inflate(R.layout.item_scheduled_alarm, parent, false)
            );
        }

        @Override
        public void onBindViewHolder(@NonNull AlarmViewHolder holder, int position) {
            AlarmInfo info = getItem(position);
            holder.title.setText(info.title());
            ZonedDateTime zdt = Instant.ofEpochMilli(info.time()).atZone(ZoneId.systemDefault());
            holder.time.setText(dateTimeFormat.format(zdt));
            holder.time.setTextColor(appTextColor);
            holder.type.setText(info.type());
            if (holder.icon != null) {
                holder.icon.setImageTintList(iconTint);
            }
        }
    }

    private static class AlarmViewHolder extends RecyclerView.ViewHolder {
        final TextView title;
        final TextView time;
        final TextView type;
        final ImageView icon;

        AlarmViewHolder(@NonNull View v) {
            super(v);
            title = v.findViewById(R.id.text_alarm_task_title);
            time = v.findViewById(R.id.text_alarm_time);
            type = v.findViewById(R.id.text_alarm_type);
            icon = v.findViewById(R.id.icon_alarm);
        }
    }
}
