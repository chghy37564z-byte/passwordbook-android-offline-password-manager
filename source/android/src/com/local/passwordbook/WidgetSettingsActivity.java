package com.local.passwordbook;

import android.appwidget.AppWidgetManager;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.FrameLayout;
import android.appwidget.AppWidgetProviderInfo;
import android.widget.LinearLayout;
import android.widget.TextView;

public final class WidgetSettingsActivity extends WidgetScreen {
    private static final String[] POSITIONS = {"主体", "按键 1", "按键 2", "按键 3"};
    private int[] routes;
    private int[] tones;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        setResult(RESULT_CANCELED);
        int id = getIntent().getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID);
        AppWidgetManager manager = AppWidgetManager.getInstance(this);
        AppWidgetProviderInfo info = manager.getAppWidgetInfo(id);
        PasswordWidgets provider = PasswordWidgets.provider(this, info);
        if (provider == null) {
            finish();
            return;
        }

        LinearLayout root = page("小部件设置", "桌面预览 · 保存后生效");
        FrameLayout preview = new FrameLayout(this);
        preview.setBackgroundColor(0xff665781);
        Bundle options = manager.getAppWidgetOptions(id);
        int width = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH);
        int height = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT);
        int maxWidth = getResources().getDisplayMetrics().widthPixels - dp(32);
        LinearLayout.LayoutParams previewSize = new LinearLayout.LayoutParams(
            Math.min(width > 0 ? dp(width) : info.minWidth, maxWidth), height > 0 ? dp(height) : info.minHeight);
        previewSize.gravity = Gravity.CENTER_HORIZONTAL;
        previewSize.bottomMargin = dp(10);
        root.addView(preview, previewSize);
        LinearLayout form = scrollBody(root);

        SharedPreferences prefs = PasswordWidgets.preferences(this, id);
        int slots = provider.slots();
        routes = state == null ? new int[slots] : state.getIntArray("routes");
        tones = state == null ? new int[slots] : state.getIntArray("tones");
        Runnable refresh = () -> {
            preview.removeAllViews();
            preview.addView(provider.render(this, routes, tones).apply(this, preview),
                new FrameLayout.LayoutParams(-1, -1));
        };
        for (int slot = 0; slot < routes.length; slot++) {
            int standard = provider.defaultRoute(slot);
            if (state == null) {
                routes[slot] = prefs.getInt("route" + slot, standard);
                tones[slot] = prefs.getInt("tone" + slot, 0);
            }
            LinearLayout panel = card(form);
            panel.addView(text(POSITIONS[slot] + " · " + PasswordWidgets.LABELS[standard], 16, true));
            choice(panel, "跳转", PasswordWidgets.LABELS, routes, slot, refresh);
            choice(panel, "配色", PasswordWidgets.COLORS, tones, slot, refresh);
        }
        refresh.run();

        root.addView(action("保存并更新桌面", R.drawable.widget_ui_primary, () -> {
            SharedPreferences.Editor editor = prefs.edit();
            for (int slot = 0; slot < routes.length; slot++) {
                editor.putInt("route" + slot, routes[slot]);
                editor.putInt("tone" + slot, tones[slot]);
            }
            editor.apply();
            provider.onUpdate(this, manager, new int[]{id});
            setResult(RESULT_OK, new Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id));
            finish();
        }));
    }

    private void choice(LinearLayout form, String title, String[] values, int[] selected, int slot, Runnable refresh) {
        TextView control = action("", R.drawable.widget_ui_button, () -> {});
        Runnable label = () -> control.setText(title + "  ·  " + values[selected[slot]] + "   ›");
        label.run();
        control.setOnClickListener(view -> {
            android.app.AlertDialog dialog = new android.app.AlertDialog.Builder(this)
                .setTitle("选择" + title)
                .setSingleChoiceItems(values, selected[slot], (picker, value) -> {
                    selected[slot] = value;
                    label.run();
                    refresh.run();
                    picker.dismiss();
                })
                .setNegativeButton("取消", null).create();
            dialog.show();
        });
        LinearLayout.LayoutParams bounds = new LinearLayout.LayoutParams(-1, -2);
        bounds.bottomMargin = dp(5);
        form.addView(control, bounds);
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putIntArray("routes", routes);
        state.putIntArray("tones", tones);
    }

}
