package com.local.passwordbook;

import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProviderInfo;
import android.content.ComponentName;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

public final class WidgetManagerActivity extends WidgetScreen {
    private static final Class<?>[] PROVIDERS = {PasswordWidgets.Tile.class, PasswordWidgets.Search.class,
        PasswordWidgets.Compact.class, PasswordWidgets.Strip.class, PasswordWidgets.Panel.class};
    private static final String[] SIZES = {"1×1", "2×1", "2×2", "4×1", "4×2"};
    private static final String[] NAMES = {"像素锁", "账号搜索", "记录概览", "快捷栏", "记录面板"};
    private static final int[] WIDTHS = {56, 148, 142, 242, 242};
    private static final int[] HEIGHTS = {54, 54, 100, 54, 100};

    @Override protected void onResume() {
        super.onResume();
        AppWidgetManager manager = AppWidgetManager.getInstance(this);
        java.util.List<AppWidgetProviderInfo> available = manager.getInstalledProvidersForPackage(getPackageName(), android.os.Process.myUserHandle());
        int[][] instances = new int[PROVIDERS.length][];
        int installed = 0;
        for (int i = 0; i < PROVIDERS.length; i++) {
            instances[i] = manager.getAppWidgetIds(new ComponentName(this, PROVIDERS[i]));
            if (instances[i].length > 0) installed++;
        }
        LinearLayout body = scrollBody(page("桌面小部件", "已添加 " + installed + " / " + PROVIDERS.length + " 种"));
        for (int i = 0; i < PROVIDERS.length; i++) {
            ComponentName component = new ComponentName(this, PROVIDERS[i]);
            AppWidgetProviderInfo info = available.stream().filter(candidate -> component.equals(candidate.provider))
                .findFirst().orElse(null);
            addCard(body, manager, info, i, instances[i]);
        }
    }

    private void addCard(LinearLayout body, AppWidgetManager manager, AppWidgetProviderInfo info, int size, int[] ids) {
        LinearLayout panel = card(body);
        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.addView(text(SIZES[size] + "  " + NAMES[size], 16, true), new LinearLayout.LayoutParams(0, -2, 1));
        TextView status = text(ids.length == 0 ? "未添加" : "已添加 " + ids.length + " 个", 13, true);
        status.setTextColor(ids.length == 0 ? MUTED : 0xff245344);
        header.addView(status);
        panel.addView(header);
        if (info == null) {
            panel.addView(text("系统未识别此尺寸", 13, false));
            return;
        }
        FrameLayout preview = new FrameLayout(this);
        preview.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        if (size == 1) preview.setBackgroundColor(0xff6b5d8c);
        getLayoutInflater().inflate(info.initialLayout, preview, true);
        LinearLayout.LayoutParams bounds = new LinearLayout.LayoutParams(dp(WIDTHS[size]), dp(HEIGHTS[size]));
        bounds.gravity = Gravity.CENTER_HORIZONTAL;
        bounds.topMargin = dp(8);
        bounds.bottomMargin = dp(7);
        panel.addView(preview, bounds);

        LinearLayout controls = new LinearLayout(this);
        controls.addView(action(ids.length == 0 ? "添加到桌面" : "再添一个",
            ids.length == 0 ? R.drawable.widget_ui_primary : R.drawable.widget_ui_button,
            () -> requestWidget(manager, info.provider)), new LinearLayout.LayoutParams(0, -2, 1));
        if (ids.length == 1) {
            LinearLayout.LayoutParams settings = new LinearLayout.LayoutParams(0, -2, 1);
            settings.leftMargin = dp(8);
            controls.addView(action("设置此部件", R.drawable.widget_ui_primary,
                () -> startActivity(PasswordWidgets.settingsIntent(this, ids[0]))), settings);
        }
        panel.addView(controls);
        if (ids.length > 1) {
            for (int i = 0; i < ids.length; i++) {
                int id = ids[i];
                panel.addView(action("设置第 " + (i + 1) + " 个", R.drawable.widget_ui_button,
                    () -> startActivity(PasswordWidgets.settingsIntent(this, id))));
            }
        }
    }

    private void requestWidget(AppWidgetManager manager, ComponentName provider) {
        try {
            if (manager.isRequestPinAppWidgetSupported() && manager.requestPinAppWidget(provider, null, null)) {
                Toast.makeText(this, "请在桌面确认添加", Toast.LENGTH_SHORT).show();
                return;
            }
        } catch (RuntimeException ignored) {}
        new android.app.AlertDialog.Builder(this).setTitle("从桌面添加")
            .setMessage("长按桌面空白处，在「安卓小部件」中找到密码本。")
            .setPositiveButton("知道了", null).show();
    }
}
