package com.example.wechatai;

import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Menu;
import android.view.MenuItem;
import android.widget.Button;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

/**
 * 主界面：权限引导 + 服务开关
 */
public class MainActivity extends AppCompatActivity {

    private TextView tvAccessibilityStatus;
    private TextView tvOverlayStatus;
    private Button btnToggleService;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        tvAccessibilityStatus = findViewById(R.id.tv_accessibility_status);
        tvOverlayStatus = findViewById(R.id.tv_overlay_status);
        btnToggleService = findViewById(R.id.btn_toggle_service);

        // 开启无障碍服务
        Button btnAccessibility = findViewById(R.id.btn_enable_accessibility);
        btnAccessibility.setOnClickListener(v -> {
            Intent intent = new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS);
            startActivity(intent);
            Toast.makeText(this, "请找到「微信AI回复助手」并开启", Toast.LENGTH_LONG).show();
        });

        // 开启悬浮窗权限
        Button btnOverlay = findViewById(R.id.btn_enable_overlay);
        btnOverlay.setOnClickListener(v -> {
            Intent intent = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:" + getPackageName()));
            startActivity(intent);
        });

        // 启动/停止悬浮窗服务
        btnToggleService.setOnClickListener(v -> {
            if (isFloatingServiceRunning()) {
                stopService(new Intent(this, FloatingWindowService.class));
                btnToggleService.setText("启动悬浮窗服务");
            } else {
                if (!Settings.canDrawOverlays(this)) {
                    Toast.makeText(this, "请先开启悬浮窗权限", Toast.LENGTH_LONG).show();
                    return;
                }
                startForegroundService(new Intent(this, FloatingWindowService.class));
                btnToggleService.setText("停止悬浮窗服务");
            }
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        updateStatusUI();
    }

    private void updateStatusUI() {
        // 无障碍服务状态
        boolean accessibilityOn = WeChatAccessibilityService.isRunning();
        tvAccessibilityStatus.setText(accessibilityOn ? "✅ 无障碍服务：已开启" : "❌ 无障碍服务：未开启");
        tvAccessibilityStatus.setTextColor(accessibilityOn ? 0xFF1AAD19 : 0xFFE53935);

        // 悬浮窗权限状态
        boolean overlayOn = Settings.canDrawOverlays(this);
        tvOverlayStatus.setText(overlayOn ? "✅ 悬浮窗权限：已授予" : "❌ 悬浮窗权限：未授予");
        tvOverlayStatus.setTextColor(overlayOn ? 0xFF1AAD19 : 0xFFE53935);

        // 服务按钮文字
        btnToggleService.setText(isFloatingServiceRunning() ? "停止悬浮窗服务" : "启动悬浮窗服务");
    }

    /**
     * 简单判断悬浮窗服务是否在运行（通过 SharedPreferences 标记）
     * 注意：Android 8+ 不推荐用 ActivityManager 检测自身服务，用标记位代替
     */
    private boolean isFloatingServiceRunning() {
        return getSharedPreferences("wechat_ai_prefs", MODE_PRIVATE)
                .getBoolean("service_running", false);
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        getMenuInflater().inflate(R.menu.main_menu, menu);
        return true;
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        if (item.getItemId() == R.id.action_settings) {
            startActivity(new Intent(this, SettingsActivity.class));
            return true;
        }
        return super.onOptionsItemSelected(item);
    }
}
