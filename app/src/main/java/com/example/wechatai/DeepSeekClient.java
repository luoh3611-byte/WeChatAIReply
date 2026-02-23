package com.example.wechatai;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.util.concurrent.TimeUnit;

import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

/**
 * DeepSeek API 客户端
 */
public class DeepSeekClient {

    private static final String API_URL = "https://api.deepseek.com/chat/completions";
    private static final MediaType JSON = MediaType.get("application/json; charset=utf-8");

    private final OkHttpClient client;

    public interface Callback {
        void onSuccess(String result);
        void onError(String error);
    }

    public DeepSeekClient() {
        client = new OkHttpClient.Builder()
                .connectTimeout(30, TimeUnit.SECONDS)
                .readTimeout(60, TimeUnit.SECONDS)
                .writeTimeout(30, TimeUnit.SECONDS)
                .build();
    }

    /**
     * 异步调用 DeepSeek API 生成回复建议
     *
     * @param apiKey      DeepSeek API Key
     * @param systemPrompt 系统提示词
     * @param chatContent  聊天内容
     * @param callback     回调
     */
    public void generateReply(String apiKey, String systemPrompt, String chatContent, Callback callback) {
        try {
            JSONObject requestBody = buildRequestBody(systemPrompt, chatContent);

            Request request = new Request.Builder()
                    .url(API_URL)
                    .addHeader("Authorization", "Bearer " + apiKey)
                    .addHeader("Content-Type", "application/json")
                    .post(RequestBody.create(requestBody.toString(), JSON))
                    .build();

            client.newCall(request).enqueue(new okhttp3.Callback() {
                @Override
                public void onFailure(Call call, IOException e) {
                    callback.onError("网络请求失败：" + e.getMessage());
                }

                @Override
                public void onResponse(Call call, Response response) throws IOException {
                    String body = response.body() != null ? response.body().string() : "";
                    if (!response.isSuccessful()) {
                        callback.onError("API 请求失败（" + response.code() + "）：" + body);
                        return;
                    }
                    try {
                        String result = parseResponse(body);
                        callback.onSuccess(result);
                    } catch (JSONException e) {
                        callback.onError("解析响应失败：" + e.getMessage());
                    }
                }
            });

        } catch (JSONException e) {
            callback.onError("构建请求失败：" + e.getMessage());
        }
    }

    /**
     * 构建请求体
     */
    private JSONObject buildRequestBody(String systemPrompt, String chatContent) throws JSONException {
        JSONObject body = new JSONObject();
        body.put("model", "deepseek-chat");
        body.put("temperature", 0.8);
        body.put("max_tokens", 512);

        JSONArray messages = new JSONArray();

        // 系统提示词
        JSONObject systemMsg = new JSONObject();
        systemMsg.put("role", "system");
        systemMsg.put("content", systemPrompt);
        messages.put(systemMsg);

        // 用户消息（聊天内容）
        JSONObject userMsg = new JSONObject();
        userMsg.put("role", "user");
        userMsg.put("content", "以下是微信聊天记录，请根据上下文给出3条回复建议：\n\n" + chatContent);
        messages.put(userMsg);

        body.put("messages", messages);
        return body;
    }

    /**
     * 解析 API 响应，提取回复文本
     */
    private String parseResponse(String responseBody) throws JSONException {
        JSONObject json = new JSONObject(responseBody);
        JSONArray choices = json.getJSONArray("choices");
        if (choices.length() == 0) {
            throw new JSONException("choices 为空");
        }
        JSONObject firstChoice = choices.getJSONObject(0);
        JSONObject message = firstChoice.getJSONObject("message");
        return message.getString("content").trim();
    }
}
