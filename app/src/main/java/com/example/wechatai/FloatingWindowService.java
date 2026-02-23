package com.example.wechatai;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.PixelFormat;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.core.app.NotificationCompat;

/**
 * 悬浮窗服务：显示AI回复建议的悬浮气泡
 */
public class FloatingWindowService extends Service {

    private static final String CHANNEL_ID = "wechat_ai_channel";
    private static final int NOTIFICATION_ID = 1001;

    private WindowManager windowManager;
    private View floatingButton;      // 悬浮触发按钮
    private View suggestionPanel;     // 建议面板

    private WindowManager.LayoutParams buttonParams;
    private WindowManager.LayoutParams panelParams;

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final DeepSeekClient deepSeekClient = new DeepSeekClient();

    private boolean isPanelVisible = false;

    @Override
    public void onCreate() {
        super.onCreate();
        createNotificationChannel();
        startForeground(NOTIFICATION_ID, buildNotification());
        windowManager = (WindowManager) getSystemService(WINDOW_SERVICE);
        createFloatingButton();
    }

    // ─────────────────────────────────────────────
    // 悬浮按钮
    // ─────────────────────────────────────────────

    private void createFloatingButton() {
        floatingButton = LayoutInflater.from(this).inflate(R.layout.layout_floating_button, null);

        buttonParams = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                PixelFormat.TRANSLUCENT
        );
        buttonParams.gravity = Gravity.TOP | Gravity.START;
        buttonParams.x = 20;
        buttonParams.y = 300;

        // 拖拽移动
        floatingButton.setOnTouchListener(new DragTouchListener());

        // 点击触发AI建议
        floatingButton.setOnClickListener(v -> {
            if (isPanelVisible) {
                hideSuggestionPanel();
            } else {
                requestAISuggestion();
            }
        });

        windowManager.addView(floatingButton, buttonParams);
    }

    // ─────────────────────────────────────────────
    // 建议面板
    // ─────────────────────────────────────────────

    private void createSuggestionPanel(String suggestions) {
        if (suggestionPanel != null) {
            windowManager.removeView(suggestionPanel);
            suggestionPanel = null;
        }

        suggestionPanel = LayoutInflater.from(this).inflate(R.layout.layout_suggestion_panel, null);

        panelParams = new WindowManager.LayoutParams(
                (int) (getResources().getDisplayMetrics().widthPixels * 0.88f),
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                PixelFormat.TRANSLUCENT
        );
        panelParams.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
        panelParams.y = 120;

        // 填充建议内容
        LinearLayout suggestionsContainer = suggestionPanel.findViewById(R.id.suggestions_container);
        String[] lines = suggestions.split("\n");
        for (String line : lines) {
            line = line.trim();
            if (line.isEmpty()) continue;
            addSuggestionItem(suggestionsContainer, line);
        }

        // 关闭按钮
        Button btnClose = suggestionPanel.findViewById(R.id.btn_close);
        btnClose.setOnClickListener(v -> hideSuggestionPanel());

        // 重新生成按钮
        Button btnRefresh = suggestionPanel.findViewById(R.id.btn_refresh);
        btnRefresh.setOnClickListener(v -> {
            hideSuggestionPanel();
            requestAISuggestion();
        });

        windowManager.addView(suggestionPanel, panelParams);
        isPanelVisible = true;
    }

    private void addSuggestionItem(LinearLayout container, String text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextSize(15f);
        tv.setTextColor(0xFF333333);
        tv.setBackgroundResource(R.drawable.bg_suggestion_item);
        int dp8 = dp2px(8);
        int dp12 = dp2px(12);
        tv.setPadding(dp12, dp8, dp12, dp8);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
        );
        lp.setMargins(0, 0, 0, dp8);
        tv.setLayoutParams(lp);

        // 点击复制
        tv.setOnClickListener(v -> {
            ClipboardManager clipboard = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            ClipData clip = ClipData.newPlainText("ai_reply", text);
            clipboard.setPrimaryClip(clip);
            Toast.makeText(this, getString(R.string.copy_success), Toast.LENGTH_SHORT).show();
            hideSuggestionPanel();
        });

        container.addView(tv);
    }

    private void hideSuggestionPanel() {
        if (suggestionPanel != null && isPanelVisible) {
            windowManager.removeView(suggestionPanel);
            suggestionPanel = null;
            isPanelVisible = false;
        }
    }

    // ─────────────────────────────────────────────
    // 调用 DeepSeek API
    // ─────────────────────────────────────────────

    private void requestAISuggestion() {
        SharedPreferences prefs = getSharedPreferences("wechat_ai_prefs", MODE_PRIVATE);
        String apiKey = prefs.getString("api_key", "");
        String systemPrompt = prefs.getString("system_prompt",
                getString(R.string.system_prompt_default));

        if (apiKey.isEmpty()) {
            Toast.makeText(this, getString(R.string.api_key_empty), Toast.LENGTH_LONG).show();
            return;
        }

        String chatContent = WeChatAccessibilityService.getChatContent();
        if (chatContent == null || chatContent.isEmpty()) {
            Toast.makeText(this, getString(R.string.no_chat_content), Toast.LENGTH_LONG).show();
            return;
        }

        // 显示加载提示
        showLoadingPanel();

        deepSeekClient.generateReply(apiKey, systemPrompt, chatContent, new DeepSeekClient.Callback() {
            @Override
            public void onSuccess(String result) {
                mainHandler.post(() -> {
                    hideLoadingPanel();
                    createSuggestionPanel(result);
                });
            }

            @Override
            public void onError(String error) {
                mainHandler.post(() -> {
                    hideLoadingPanel();
                    Toast.makeText(FloatingWindowService.this, "生成失败：" + error, Toast.LENGTH_LONG).show();
                });
            }
        });
    }

    // ─────────────────────────────────────────────
    // 加载中面板
    // ─────────────────────────────────────────────

    private View loadingPanel;

    private void showLoadingPanel() {
        if (loadingPanel != null) return;
        loadingPanel = LayoutInflater.from(this).inflate(R.layout.layout_loading, null);
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                PixelFormat.TRANSLUCENT
        );
        lp.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
        lp.y = 120;
        windowManager.addView(loadingPanel, lp);
    }

    private void hideLoadingPanel() {
        if (loadingPanel != null) {
            windowManager.removeView(loadingPanel);
            loadingPanel = null;
        }
    }

    // ─────────────────────────────────────────────
    // 拖拽监听
    // ─────────────────────────────────────────────

    private class DragTouchListener implements View.OnTouchListener {
        private int initialX, initialY;
        private float initialTouchX, initialTouchY;
        private long touchDownTime;

        @Override
        public boolean onTouch(View v, MotionEvent event) {
            switch (event.getAction()) {
                case MotionEvent.ACTION_DOWN:
                    initialX = buttonParams.x;
                    initialY = buttonParams.y;
                    initialTouchX = event.getRawX();
                    initialTouchY = event.getRawY();
                    touchDownTime = System.currentTimeMillis();
                    return true;

                case MotionEvent.ACTION_MOVE:
                    buttonParams.x = initialX + (int) (event.getRawX() - initialTouchX);
                    buttonParams.y = initialY + (int) (event.getRawY() - initialTouchY);
                    windowManager.updateViewLayout(floatingButton, buttonParams);
                    return true;

                case MotionEvent.ACTION_UP:
                    // 如果移动距离很小且时间短，视为点击
                    float dx = Math.abs(event.getRawX() - initialTouchX);
                    float dy = Math.abs(event.getRawY() - initialTouchY);
                    long duration = System.currentTimeMillis() - touchDownTime;
                    if (dx < 10 && dy < 10 && duration < 300) {
                        v.performClick();
                    }
                    return true;
            }
            return false;
        }
    }

    // ─────────────────────────────────────────────
    // 通知
    // ─────────────────────────────────────────────

    private void createNotificationChannel() {
        NotificationChannel channel = new NotificationChannel(
                CHANNEL_ID,
                getString(R.string.channel_name),
                NotificationManager.IMPORTANCE_LOW
        );
        channel.setDescription(getString(R.string.channel_desc));
        NotificationManager manager = getSystemService(NotificationManager.class);
        manager.createNotificationChannel(channel);
    }

    private Notification buildNotification() {
        Intent intent = new Intent(this, MainActivity.class);
        PendingIntent pi = PendingIntent.getActivity(this, 0, intent,
                PendingIntent.FLAG_IMMUTABLE);
        return new NotificationCompat.Builder(this, CHANNEL_ID)
                .setContentTitle(getString(R.string.notification_title))
                .setContentText(getString(R.string.notification_text))
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentIntent(pi)
                .build();
    }

    // ─────────────────────────────────────────────
    // 工具方法
    // ─────────────────────────────────────────────

    private int dp2px(int dp) {
        float density = getResources().getDisplayMetrics().density;
        return (int) (dp * density + 0.5f);
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        if (floatingButton != null) windowManager.removeView(floatingButton);
        if (suggestionPanel != null) windowManager.removeView(suggestionPanel);
        if (loadingPanel != null) windowManager.removeView(loadingPanel);
    }
}
