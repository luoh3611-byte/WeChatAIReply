package com.example.wechatai;

import android.content.SharedPreferences;
import android.os.Bundle;
import android.widget.Button;
import android.widget.EditText;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

/**
 * 设置界面：填写 API Key 和自定义提示词
 */
public class SettingsActivity extends AppCompatActivity {

    private EditText etApiKey;
    private EditText etSystemPrompt;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_settings);

        if (getSupportActionBar() != null) {
            getSupportActionBar().setDisplayHomeAsUpEnabled(true);
            getSupportActionBar().setTitle("设置");
        }

        etApiKey = findViewById(R.id.et_api_key);
        etSystemPrompt = findViewById(R.id.et_system_prompt);

        // 加载已保存的设置
        SharedPreferences prefs = getSharedPreferences("wechat_ai_prefs", MODE_PRIVATE);
        etApiKey.setText(prefs.getString("api_key", ""));
        etSystemPrompt.setText(prefs.getString("system_prompt",
                getString(R.string.system_prompt_default)));

        // 保存按钮
        Button btnSave = findViewById(R.id.btn_save);
        btnSave.setOnClickListener(v -> saveSettings());
    }

    private void saveSettings() {
        String apiKey = etApiKey.getText().toString().trim();
        String systemPrompt = etSystemPrompt.getText().toString().trim();

        if (apiKey.isEmpty()) {
            etApiKey.setError("API Key 不能为空");
            return;
        }

        if (systemPrompt.isEmpty()) {
            systemPrompt = getString(R.string.system_prompt_default);
        }

        SharedPreferences.Editor editor = getSharedPreferences("wechat_ai_prefs", MODE_PRIVATE).edit();
        editor.putString("api_key", apiKey);
        editor.putString("system_prompt", systemPrompt);
        editor.apply();

        Toast.makeText(this, "设置已保存", Toast.LENGTH_SHORT).show();
        finish();
    }

    @Override
    public boolean onSupportNavigateUp() {
        finish();
        return true;
    }
}
