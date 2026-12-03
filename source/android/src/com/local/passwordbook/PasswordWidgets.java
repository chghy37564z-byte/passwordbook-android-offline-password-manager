package com.local.passwordbook;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.appwidget.AppWidgetProviderInfo;
import android.widget.RemoteViews;

public abstract class PasswordWidgets extends AppWidgetProvider {
    static final String ROUTE = "com.local.passwordbook.WIDGET_ROUTE";
    private static final String SUMMARY = "widget_summary";
    static final String[] ROUTES = {"home", "search", "add", "history", "transfer", "settings"};
    static final String[] LABELS = {"打开密码本", "搜索账号", "新增账号", "最近记录", "导入 / 备份", "小部件设置"};
    static final String[] COLORS = {"原配色", "奶油米", "樱粉", "晴空蓝", "薄荷青", "电光紫", "蜜橙", "银灰", "雾靛"};
    static final int[] TONES = {0, R.drawable.widget_tone_cream, R.drawable.widget_tone_pink,
        R.drawable.widget_tone_sky, R.drawable.widget_tone_mint, R.drawable.widget_tone_violet,
        R.drawable.widget_tone_orange, R.drawable.widget_tone_silver, R.drawable.widget_tone_graphite};
    private static final int[] TARGETS = {R.id.widget_root, R.id.widget_search, R.id.widget_add, R.id.widget_history};
    private static final int[] BACKGROUNDS = {R.id.widget_bg_root, R.id.widget_bg_search, R.id.widget_bg_add, R.id.widget_bg_history};
    private static final int[] ICONS = {R.id.widget_icon_root, R.id.widget_icon_search, R.id.widget_icon_add, R.id.widget_icon_history};
    private static final int[] TEXT = {R.id.widget_label_root, R.id.widget_label_search, R.id.widget_label_add, R.id.widget_label_history};
    private static final int[] ROUTE_ICONS = {R.drawable.widget_pixel_lock, R.drawable.widget_search, R.drawable.widget_add,
        R.drawable.widget_history, R.drawable.widget_transfer, R.drawable.widget_settings};
    private final int layout;
    private final String rootAction;

    protected PasswordWidgets(int layout, String rootAction) {
        this.layout = layout;
        this.rootAction = rootAction;
    }

    @Override public void onReceive(Context context, Intent intent) {
        super.onReceive(context, intent);
        if (Intent.ACTION_MY_PACKAGE_REPLACED.equals(intent.getAction())) {
            AppWidgetManager manager = AppWidgetManager.getInstance(context);
            onUpdate(context, manager, manager.getAppWidgetIds(new ComponentName(context, getClass())));
        }
    }

    @Override public void onUpdate(Context context, AppWidgetManager manager, int[] ids) {
        for (int id : ids) {
            SharedPreferences settings = preferences(context, id);
            int[] routes = new int[slots()];
            int[] tones = new int[slots()];
            for (int slot = 0; slot < slots(); slot++) {
                routes[slot] = settings.getInt("route" + slot, defaultRoute(slot));
                tones[slot] = settings.getInt("tone" + slot, 0);
            }
            RemoteViews widget = render(context, routes, tones);
            for (int slot = 0; slot < slots(); slot++) {
                widget.setOnClickPendingIntent(TARGETS[slot], open(context, ROUTES[routes[slot]], id));
            }
            manager.updateAppWidget(id, widget);
        }
    }

    RemoteViews render(Context context, int[] routes, int[] tones) {
        RemoteViews widget = new RemoteViews(context.getPackageName(), layout);
        if (layout == R.layout.widget_2x2 || layout == R.layout.widget_4x2) {
            int count = context.getSharedPreferences(SUMMARY, Context.MODE_PRIVATE).getInt("count", -1);
            widget.setTextViewText(R.id.widget_count, count < 0 ? "—" : Integer.toString(count));
        }
        for (int slot = 0; slot < slots(); slot++) {
            int entry = routes[slot];
            int tone = tones[slot];
            if (tone != 0) widget.setImageViewResource(BACKGROUNDS[slot], TONES[tone]);
            if (entry == defaultRoute(slot)) continue;
            if (slot != 0 || slots() == 1) widget.setImageViewResource(ICONS[slot], ROUTE_ICONS[entry]);
            if (slot != 0 || layout == R.layout.widget_2x1) widget.setTextViewText(TEXT[slot], LABELS[entry]);
            widget.setContentDescription(TARGETS[slot], LABELS[entry]);
        }
        return widget;
    }

    int slots() {
        if (layout == R.layout.widget_2x2) return 3;
        if (layout == R.layout.widget_4x1 || layout == R.layout.widget_4x2) return 4;
        return 1;
    }

    int defaultRoute(int slot) {
        return slot == 0 && rootAction.equals("search") ? 1 : slot;
    }

    static SharedPreferences preferences(Context context, int id) {
        return context.getSharedPreferences("widget_" + id, Context.MODE_PRIVATE);
    }

    @Override public void onDeleted(Context context, int[] ids) {
        for (int id : ids) context.deleteSharedPreferences("widget_" + id);
    }

    static PasswordWidgets provider(Context context, AppWidgetProviderInfo info) {
        if (info == null || !context.getPackageName().equals(info.provider.getPackageName())) return null;
        String name = info.provider.getClassName();
        if (name.equals(Tile.class.getName())) return new Tile();
        if (name.equals(Search.class.getName())) return new Search();
        if (name.equals(Compact.class.getName())) return new Compact();
        if (name.equals(Strip.class.getName())) return new Strip();
        return name.equals(Panel.class.getName()) ? new Panel() : null;
    }

    static Intent settingsIntent(Context context, int id) {
        return new Intent(context, WidgetSettingsActivity.class)
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id);
    }

    static void updateCount(Context context, int count) {
        if (count < 0) return;
        android.content.SharedPreferences preferences = context.getSharedPreferences(SUMMARY, Context.MODE_PRIVATE);
        if (preferences.getInt("count", -1) == count) return;
        preferences.edit().putInt("count", count).apply();
        AppWidgetManager manager = AppWidgetManager.getInstance(context);
        PasswordWidgets compact = new Compact();
        PasswordWidgets panel = new Panel();
        compact.onUpdate(context, manager, manager.getAppWidgetIds(new ComponentName(context, Compact.class)));
        panel.onUpdate(context, manager, manager.getAppWidgetIds(new ComponentName(context, Panel.class)));
    }

    private static PendingIntent open(Context context, String route, int id) {
        Intent intent = route.equals("settings") ? settingsIntent(context, id)
            : new Intent(context, MainActivity.class).putExtra(ROUTE, route)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        intent.setAction(ROUTE + "." + route + "." + id).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        return PendingIntent.getActivity(context, 0, intent, PendingIntent.FLAG_IMMUTABLE);
    }

    public static final class Tile extends PasswordWidgets {
        public Tile() { super(R.layout.widget_1x1, "home"); }
    }
    public static final class Search extends PasswordWidgets {
        public Search() { super(R.layout.widget_2x1, "search"); }
    }
    public static final class Compact extends PasswordWidgets {
        public Compact() { super(R.layout.widget_2x2, "home"); }
    }
    public static final class Strip extends PasswordWidgets {
        public Strip() { super(R.layout.widget_4x1, "home"); }
    }
    public static final class Panel extends PasswordWidgets {
        public Panel() { super(R.layout.widget_4x2, "home"); }
    }
}
