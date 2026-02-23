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
import android.util.Log;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.core.app.NotificationCompat;

/**
 * 悬浮窗服务：显示AI回复建议的悬浮气泡
 */
public class FloatingWindowService extends Service {

    private static final String TAG = "FloatingWindowService";
    private static final String CHANNEL_ID = "wechat_ai_channel";
    private static final int NOTIFICATION_ID = 1001;

    private WindowManager windowManager;
    private View floatingButton;
    private View suggestionPanel;
    private View loadingPanel;

    private WindowManager.LayoutParams buttonParams;
    private WindowManager.LayoutParams panelParams;

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final DeepSeekClient deepSeekClient = new DeepSeekClient();

    private boolean isPanelVisible = false;

    @Override
    public void onCreate() {
        super.onCreate();
        Log.d(TAG, "FloatingWindowService onCreate");
        createNotificationChannel();
        startForeground(NOTIFICATION_ID, buildNotification());
        windowManager = (WindowManager) getSystemService(WINDOW_SERVICE);
        createFloatingButton();
        // 标记服务运行中
        getSharedPreferences("wechat_ai_prefs", MODE_PRIVATE)
                .edit().putBoolean("service_running", true).apply();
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

        // 使用改进的触摸监听器，直接在 ACTION_UP 里处理点击
        floatingButton.setOnTouchListener(new View.OnTouchListener() {
            private int initialX, initialY;
            private float initialTouchX, initialTouchY;
            private long touchDownTime;
            private boolean moved = false;

            @Override
            public boolean onTouch(View v, MotionEvent event) {
                switch (event.getAction()) {
                    case MotionEvent.ACTION_DOWN:
                        initialX = buttonParams.x;
                        initialY = buttonParams.y;
                        initialTouchX = event.getRawX();
                        initialTouchY = event.getRawY();
                        touchDownTime = System.currentTimeMillis();
                        moved = false;
                        return true;

                    case MotionEvent.ACTION_MOVE:
                        float dx = event.getRawX() - initialTouchX;
                        float dy = event.getRawY() - initialTouchY;
                        if (Math.abs(dx) > 5 || Math.abs(dy) > 5) {
                            moved = true;
                        }
                        buttonParams.x = initialX + (int) dx;
                        buttonParams.y = initialY + (int) dy;
                        try {
                            windowManager.updateViewLayout(floatingButton, buttonParams);
                        } catch (Exception e) {
                            Log.e(TAG, "updateViewLayout error", e);
                        }
                        return true;

                    case MotionEvent.ACTION_UP:
                        long duration = System.currentTimeMillis() - touchDownTime;
                        float totalDx = Math.abs(event.getRawX() - initialTouchX);
                        float totalDy = Math.abs(event.getRawY() - initialTouchY);
                        // 判断为点击：移动距离小且时间短
                        if (!moved && totalDx < 15 && totalDy < 15 && duration < 500) {
                            Log.d(TAG, "Button clicked!");
                            handleButtonClick();
                        }
                        return true;
                }
                return false;
            }
        });

        try {
            windowManager.addView(floatingButton, buttonParams);
            Log.d(TAG, "Floating button added to window");
        } catch (Exception e) {
            Log.e(TAG, "Failed to add floating button", e);
            Toast.makeText(this, "悬浮窗创建失败：" + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private void handleButtonClick() {
        if (isPanelVisible) {
            hideSuggestionPanel();
        } else {
            requestAISuggestion();
        }
    }

    // ─────────────────────────────────────────────
    // 建议面板
    // ─────────────────────────────────────────────

    private void createSuggestionPanel(String suggestions) {
        if (suggestionPanel != null) {
            try {
                windowManager.removeView(suggestionPanel);
            } catch (Exception e) {
                Log.e(TAG, "removeView error", e);
            }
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
        int count = 0;
        for (String line : lines) {
            line = line.trim();
            if (line.isEmpty()) continue;
            addSuggestionItem(suggestionsContainer, line);
            count++;
        }

        // 如果没有解析到任何条目，把整个内容作为一条
        if (count == 0) {
            addSuggestionItem(suggestionsContainer, suggestions.trim());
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

        try {
            windowManager.addView(suggestionPanel, panelParams);
            isPanelVisible = true;
        } catch (Exception e) {
            Log.e(TAG, "Failed to add suggestion panel", e);
        }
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
        tv.setClickable(true);

        // 点击复制
        tv.setOnClickListener(v -> {
            ClipboardManager clipboard = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            ClipData clip = ClipData.newPlainText("ai_reply", text);
            clipboard.setPrimaryClip(clip);
            Toast.makeText(this, "✅ 已复制到剪贴板", Toast.LENGTH_SHORT).show();
            hideSuggestionPanel();
        });

        container.addView(tv);
    }

    private void hideSuggestionPanel() {
        if (suggestionPanel != null && isPanelVisible) {
            try {
                windowManager.removeView(suggestionPanel);
            } catch (Exception e) {
                Log.e(TAG, "removeView error", e);
            }
            suggestionPanel = null;
            isPanelVisible = false;
        }
    }

    // ─────────────────────────────────────────────
    // 调用 DeepSeek API
    // ─────────────────────────────────────────────

    private void requestAISuggestion() {
        Log.d(TAG, "requestAISuggestion called");

        SharedPreferences prefs = getSharedPreferences("wechat_ai_prefs", MODE_PRIVATE);
        String apiKey = prefs.getString("api_key", "");
        String systemPrompt = prefs.getString("system_prompt",
                getString(R.string.system_prompt_default));

        if (apiKey.isEmpty()) {
            Toast.makeText(this, "❌ 请先在设置中填写DeepSeek API Key", Toast.LENGTH_LONG).show();
            return;
        }

        // 主动触发一次无障碍服务刷新
        WeChatAccessibilityService.refreshContent();

        // 稍等一下再读取内容（给无障碍服务时间刷新）
        mainHandler.postDelayed(() -> {
            String chatContent = WeChatAccessibilityService.getChatContent();
            Log.d(TAG, "chatContent: " + (chatContent == null ? "null" : chatContent.substring(0, Math.min(50, chatContent.length()))));

            if (chatContent == null || chatContent.isEmpty()) {
                Toast.makeText(this, "⚠️ 未检测到聊天内容\n请确保：\n1. 无障碍服务已开启\n2. 当前在微信聊天界面", Toast.LENGTH_LONG).show();
                return;
            }

            Toast.makeText(this, "🤖 正在生成回复建议...", Toast.LENGTH_SHORT).show();
            showLoadingPanel();

            deepSeekClient.generateReply(apiKey, systemPrompt, chatContent, new DeepSeekClient.Callback() {
                @Override
                public void onSuccess(String result) {
                    Log.d(TAG, "API success: " + result.substring(0, Math.min(50, result.length())));
                    mainHandler.post(() -> {
                        hideLoadingPanel();
                        createSuggestionPanel(result);
                    });
                }

                @Override
                public void onError(String error) {
                    Log.e(TAG, "API error: " + error);
                    mainHandler.post(() -> {
                        hideLoadingPanel();
                        Toast.makeText(FloatingWindowService.this, "❌ 生成失败：" + error, Toast.LENGTH_LONG).show();
                    });
                }
            });
        }, 300);
    }

    // ─────────────────────────────────────────────
    // 加载中面板
    // ─────────────────────────────────────────────

    private void showLoadingPanel() {
        if (loadingPanel != null) return;
        try {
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
        } catch (Exception e) {
            Log.e(TAG, "showLoadingPanel error", e);
        }
    }

    private void hideLoadingPanel() {
        if (loadingPanel != null) {
            try {
                windowManager.removeView(loadingPanel);
            } catch (Exception e) {
                Log.e(TAG, "hideLoadingPanel error", e);
            }
            loadingPanel = null;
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
        getSharedPreferences("wechat_ai_prefs", MODE_PRIVATE)
                .edit().putBoolean("service_running", false).apply();
        try {
            if (floatingButton != null) windowManager.removeView(floatingButton);
            if (suggestionPanel != null) windowManager.removeView(suggestionPanel);
            if (loadingPanel != null) windowManager.removeView(loadingPanel);
        } catch (Exception e) {
            Log.e(TAG, "onDestroy cleanup error", e);
        }
    }
}
