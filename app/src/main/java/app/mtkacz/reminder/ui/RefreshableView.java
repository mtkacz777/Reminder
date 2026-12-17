package app.mtkacz.reminder.ui;

/**
 * Implemented by main-view fragments that can reload their displayed data on demand
 * without invoking lifecycle callbacks manually.
 */
public interface RefreshableView {
    void refreshData();
}
