package com.local.passwordbook;

import android.app.Activity;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.WindowInsets;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

abstract class WidgetScreen extends Activity {
    static final int INK = 0xff30244e;
    static final int MUTED = 0xff5c5075;
    private static final int PAGE = 0xffeee9f6;

    int dp(int size) {
        return Math.round(size * getResources().getDisplayMetrics().density);
    }

    LinearLayout column() {
        LinearLayout view = new LinearLayout(this);
        view.setOrientation(LinearLayout.VERTICAL);
        return view;
    }

    TextView text(String value, int size, boolean bold) {
        TextView label = new TextView(this);
        label.setText(value);
        label.setTextColor(INK);
        label.setTextSize(size);
        if (bold) label.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        return label;
    }

    TextView action(String value, int background, Runnable click) {
        TextView label = text(value, 14, true);
        label.setGravity(Gravity.CENTER);
        label.setMinHeight(dp(48));
        label.setPadding(dp(10), dp(5), dp(10), dp(8));
        label.setBackgroundResource(background);
        android.util.TypedValue feedback = new android.util.TypedValue();
        if (getTheme().resolveAttribute(android.R.attr.selectableItemBackground, feedback, true)) {
            label.setForeground(getDrawable(feedback.resourceId));
        }
        label.setFocusable(true);
        label.setAccessibilityDelegate(new android.view.View.AccessibilityDelegate() {
            @Override public void onInitializeAccessibilityNodeInfo(android.view.View view, android.view.accessibility.AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(view, info);
                info.setClassName(android.widget.Button.class.getName());
            }
        });
        label.setOnClickListener(view -> click.run());
        return label;
    }

    LinearLayout page(String title, String subtitle) {
        LinearLayout root = column();
        root.setBackgroundColor(PAGE);
        root.setPadding(dp(14), dp(10), dp(14), dp(10));
        if (android.os.Build.VERSION.SDK_INT >= 35) {
            root.setOnApplyWindowInsetsListener((view, insets) -> {
                android.graphics.Insets safe = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                view.setPadding(dp(14) + safe.left, dp(10) + safe.top, dp(14) + safe.right, dp(10) + safe.bottom);
                return insets;
            });
        }
        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.addView(action("返回", R.drawable.widget_ui_button, this::finish));
        TextView heading = text(title, 21, true);
        heading.setPadding(dp(10), 0, 0, 0);
        bar.addView(heading, new LinearLayout.LayoutParams(0, -2, 1));
        root.addView(bar);
        TextView caption = text(subtitle, 13, false);
        caption.setTextColor(MUTED);
        caption.setPadding(dp(2), dp(8), dp(2), dp(10));
        root.addView(caption);
        setContentView(root);
        return root;
    }

    LinearLayout scrollBody(LinearLayout root) {
        ScrollView scroll = new ScrollView(this);
        scroll.setClipToPadding(false);
        LinearLayout body = column();
        scroll.addView(body);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        return body;
    }

    LinearLayout card(LinearLayout body) {
        LinearLayout card = column();
        card.setBackgroundResource(R.drawable.widget_ui_card);
        card.setPadding(dp(12), dp(11), dp(12), dp(13));
        LinearLayout.LayoutParams margin = new LinearLayout.LayoutParams(-1, -2);
        margin.bottomMargin = dp(9);
        body.addView(card, margin);
        return card;
    }
}
