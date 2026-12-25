package dev.ytgestures;

import android.app.Activity;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsetsController;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import java.util.LinkedHashMap;
import java.util.Map;

public final class MainActivity extends Activity implements SettingsApplication.Listener {
    private static final int BG = Color.rgb(246, 248, 252);
    private static final int INK = Color.rgb(25, 34, 52);
    private static final int MUTED = Color.rgb(103, 116, 139);
    private static final int BLUE = Color.rgb(68, 104, 245);
    private final Map<String, Switch> toggles = new LinkedHashMap<>();
    private TextView summary, badge;
    private SettingsApplication settings;
    private boolean rendering;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        settings = (SettingsApplication) getApplication();

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(BG);
        scroll.setClipToPadding(false);
        scroll.setPadding(dp(18), dp(12), dp(18), dp(24));
        if (android.os.Build.VERSION.SDK_INT >= 35) {
            scroll.setOnApplyWindowInsetsListener((view, insets) -> {
                android.graphics.Insets bars = insets.getInsets(
                        android.view.WindowInsets.Type.systemBars()
                                | android.view.WindowInsets.Type.displayCutout());
                view.setPadding(dp(18) + bars.left, dp(12) + bars.top,
                        dp(18) + bars.right, dp(24) + bars.bottom);
                return insets;
            });
        }

        LinearLayout page = column();
        scroll.addView(page, new ScrollView.LayoutParams(-1, -2));
        page.addView(buildHeader(), margins(0, 0, 0, 22));

        LinearLayout sectionTitle = column();
        TextView eyebrow = label("播放手势", 13, BLUE, true);
        sectionTitle.addView(eyebrow);
        TextView section = label("按你的习惯自由组合", 24, INK, true);
        section.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        sectionTitle.addView(section, margins(0, 3, 0, 2));
        summary = label("", 13, MUTED, false);
        sectionTitle.addView(summary);
        page.addView(sectionTitle, margins(2, 0, 2, 14));

        LinearLayout features = column();
        addFeature(features, "☼", "亮度调节", "左侧上下滑动调整 YouTube 播放亮度",
                SettingsStore.KEY_BRIGHTNESS, Color.rgb(242, 166, 56));
        addFeature(features, "◖", "音量调节", "右侧上下滑动调整媒体音量",
                SettingsStore.KEY_VOLUME, Color.rgb(83, 151, 224));
        addFeature(features, "↔", "进度拖动", "水平滑动预览，松手后跳转到目标位置",
                SettingsStore.KEY_SEEK, Color.rgb(83, 181, 136));
        addFeature(features, "2×", "长按倍速", "长按 500 ms 临时加速，松手恢复原速",
                SettingsStore.KEY_SPEED, Color.rgb(171, 111, 218));
        addFeature(features, "▤", "全屏隐藏推荐", "仅在全屏视频中隐藏上滑展开的推荐视频",
                SettingsStore.KEY_HIDE_RECOMMENDATIONS, Color.rgb(213, 112, 91));
        addFeature(features, "Ⅱ", "双击暂停 / 继续", "双击全屏画面，替代原生双击快进快退",
                SettingsStore.KEY_DOUBLE_TAP, Color.rgb(83, 151, 224));
        addFeature(features, "■", "离开视频停止播放", "关闭应用内小窗，禁止画中画和后台续播；退出全屏仍继续",
                SettingsStore.KEY_STOP_ON_EXIT, Color.rgb(213, 112, 91));
        page.addView(features);
        page.addView(buildTipCard(), margins(0, 18, 0, 12));
        TextView footer = label("仅作用于官方 YouTube · 修改开关后请强行停止并重新打开 YouTube",
                12, MUTED, false);
        footer.setGravity(Gravity.CENTER);
        page.addView(footer, margins(8, 0, 8, 0));
        setContentView(scroll);
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            WindowInsetsController bars = getWindow().getInsetsController();
            if (bars != null) {
                int light = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS;
                if (android.os.Build.VERSION.SDK_INT >= 35)
                    light |= WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
                bars.setSystemBarsAppearance(light, light);
            }
        }
    }

    private View buildHeader() {
        LinearLayout header = column();
        header.setPadding(dp(22), dp(22), dp(22), dp(21));
        GradientDrawable background = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                new int[]{Color.rgb(18, 29, 55), Color.rgb(43, 67, 110)});
        background.setCornerRadius(dp(26));
        header.setBackground(background);
        header.setElevation(dp(4));

        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        TextView mark = label("YT", 14, Color.WHITE, true);
        mark.setGravity(Gravity.CENTER);
        mark.setBackground(round(Color.rgb(239, 73, 78), 15));
        top.addView(mark, size(42, 42));
        LinearLayout titleBox = column();
        TextView title = label("YouTube 手势", 25, Color.WHITE, true);
        title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        titleBox.addView(title);
        TextView subtitle = label("播放体验控制中心", 13, Color.rgb(193, 207, 232), false);
        titleBox.addView(subtitle, margins(0, 2, 0, 0));
        top.addView(titleBox, weight(1, 0, 13, 0, 0));
        header.addView(top);

        badge = label(getString(R.string.disconnected), 12, Color.rgb(218, 228, 249), false);
        badge.setGravity(Gravity.CENTER);
        badge.setPadding(dp(12), dp(6), dp(12), dp(6));
        badge.setBackground(round(Color.argb(42, 255, 255, 255), 20));
        header.addView(badge, margins(0, 20, 0, 0));
        return header;
    }

    private View buildTipCard() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setPadding(dp(16), dp(14), dp(16), dp(14));
        card.setBackground(round(Color.WHITE, 20));
        card.setElevation(dp(1));

        TextView icon = label("i", 16, BLUE, true);
        icon.setGravity(Gravity.CENTER);
        icon.setBackground(round(Color.rgb(232, 238, 255), 20));
        card.addView(icon, size(34, 34));
        TextView text = label("横屏普通视频时，在画面中部操作。边缘、进度条和按钮会自动避让。",
                13, MUTED, false);
        text.setLineSpacing(0, 1.15f);
        card.addView(text, weight(1, 0, 11, 0, 0));
        return card;
    }

    private void addFeature(LinearLayout parent, String iconText, String title, String description,
                            String key, int iconColor) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setPadding(dp(15), dp(14), dp(12), dp(14));
        card.setBackground(round(Color.WHITE, 20));
        card.setElevation(dp(1));

        TextView icon = label(iconText, iconText.equals("2×") ? 14 : 23, iconColor, true);
        icon.setGravity(Gravity.CENTER);
        icon.setBackground(round(lighten(iconColor), 17));
        card.addView(icon, size(48, 48));

        LinearLayout copy = column();
        TextView titleView = label(title, 16, INK, true);
        titleView.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        copy.addView(titleView);
        TextView descriptionView = label(description, 12, MUTED, false);
        descriptionView.setLineSpacing(0, 1.1f);
        copy.addView(descriptionView, margins(0, 4, 0, 0));
        card.addView(copy, weight(1, 0, 13, 0, 0));

        Switch toggle = new Switch(this);
        toggle.setShowText(false);
        toggle.setContentDescription(title + "开关");
        toggles.put(key, toggle);
        toggle.setEnabled(false);
        toggle.setThumbTintList(switchColors(Color.WHITE, Color.rgb(166, 177, 195)));
        toggle.setTrackTintList(switchColors(BLUE, Color.rgb(222, 227, 235)));
        toggle.setOnCheckedChangeListener((button, checked) -> {
            if (!rendering) settings.change(key, checked);
        });
        toggle.setMinHeight(dp(48));
        card.addView(toggle, new LinearLayout.LayoutParams(-2, -2));
        parent.addView(card, margins(0, 0, 0, 10));
    }

    @Override protected void onStart() {
        super.onStart();
        settings.subscribe(this);
    }

    @Override protected void onStop() {
        settings.unsubscribe(this);
        super.onStop();
    }

    @Override public void render(SettingsStore snapshot, int status) {
        badge.setText(status);
        badge.setOnClickListener(status == R.string.sync_error ? v -> settings.retry() : null);
        badge.setClickable(status == R.string.sync_error);
        summary.setText(snapshot == null ? getString(R.string.unavailable)
                : getString(R.string.enabled_summary, snapshot.count(), toggles.size()));
        rendering = true;
        try {
            for (Map.Entry<String, Switch> entry : toggles.entrySet()) {
                Switch toggle = entry.getValue();
                toggle.setEnabled(status == R.string.connected);
                if (status != R.string.syncing)
                    toggle.setChecked(snapshot != null && snapshot.enabled(entry.getKey()));
            }
        } finally {
            rendering = false;
        }
    }

    private LinearLayout column() {
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        return layout;
    }

    private TextView label(String text, float textSize, int color, boolean bold) {
        TextView view = new TextView(this);
        view.setText(text);
        view.setTextSize(textSize);
        view.setTextColor(color);
        view.setTypeface(Typeface.DEFAULT, bold ? Typeface.BOLD : Typeface.NORMAL);
        return view;
    }

    private GradientDrawable round(int color, int radiusDp) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(color);
        drawable.setCornerRadius(dp(radiusDp));
        return drawable;
    }

    private ColorStateList switchColors(int checked, int unchecked) {
        return new ColorStateList(new int[][]{
                new int[]{android.R.attr.state_checked}, new int[]{}
        }, new int[]{checked, unchecked});
    }

    private int lighten(int color) {
        return Color.rgb((Color.red(color) + 255) / 2,
                (Color.green(color) + 255) / 2, (Color.blue(color) + 255) / 2);
    }

    private LinearLayout.LayoutParams size(int width, int height) {
        return new LinearLayout.LayoutParams(dp(width), dp(height));
    }

    private LinearLayout.LayoutParams weight(int width, int height, int left, int top, int right) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(width == 1 ? 0 : dp(width),
                height == 0 ? -2 : dp(height), 1);
        params.setMargins(dp(left), dp(top), dp(right), 0);
        return params;
    }

    private LinearLayout.LayoutParams margins(int left, int top, int right, int bottom) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.setMargins(dp(left), dp(top), dp(right), dp(bottom));
        return params;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
