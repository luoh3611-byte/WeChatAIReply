package com.example.wechatai;

import android.accessibilityservice.AccessibilityService;
import android.content.Intent;
import android.util.Log;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;

import java.util.ArrayList;
import java.util.List;

/**
 * 无障碍服务：监控微信聊天界面，提取聊天内容
 */
public class WeChatAccessibilityService extends AccessibilityService {

    private static final String TAG = "WeChatA11yService";

    // 静态实例，供其他组件访问
    private static WeChatAccessibilityService instance;

    // 当前聊天内容缓存
    private static final List<String> chatMessages = new ArrayList<>();
    private static String currentChatTitle = "";

    // 需要跳过的 view id 关键词（输入框、时间戳等）
    private static final String[] SKIP_ID_KEYWORDS = {
            "input", "edit", "send", "emoji", "more", "voice", "toolbar"
    };

    @Override
    public void onServiceConnected() {
        super.onServiceConnected();
        instance = this;
        Log.d(TAG, "Accessibility service connected");
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event == null) return;

        String packageName = "";
        if (event.getPackageName() != null) {
            packageName = event.getPackageName().toString();
        }

        // 只处理微信的事件
        if (!"com.tencent.mm".equals(packageName)) return;

        int eventType = event.getEventType();
        if (eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
                || eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED) {
            extractChatContent();
        }
    }

    /**
     * 外部主动触发刷新（FloatingWindowService 点击时调用）
     */
    public static void refreshContent() {
        if (instance != null) {
            instance.extractChatContent();
        }
    }

    /**
     * 从当前窗口提取聊天内容
     */
    private void extractChatContent() {
        AccessibilityNodeInfo rootNode = getRootInActiveWindow();
        if (rootNode == null) {
            Log.d(TAG, "rootNode is null");
            return;
        }

        List<String> messages = new ArrayList<>();
        String title = "";

        // 尝试获取聊天标题（联系人名称）
        // 微信标题栏 id 可能随版本变化，用多个候选 id
        String[] titleIds = {
                "com.tencent.mm:id/j6",
                "com.tencent.mm:id/b4z",
                "com.tencent.mm:id/conversation_title",
                "com.tencent.mm:id/title"
        };
        for (String titleId : titleIds) {
            List<AccessibilityNodeInfo> titleNodes = rootNode.findAccessibilityNodeInfosByViewId(titleId);
            if (titleNodes != null && !titleNodes.isEmpty()) {
                AccessibilityNodeInfo titleNode = titleNodes.get(0);
                if (titleNode.getText() != null && !titleNode.getText().toString().isEmpty()) {
                    title = titleNode.getText().toString();
                    Log.d(TAG, "Found title with id " + titleId + ": " + title);
                    break;
                }
            }
        }

        // 用递归遍历方式提取所有消息文本（更通用，不依赖 resource-id）
        traverseNode(rootNode, messages);

        Log.d(TAG, "Extracted " + messages.size() + " messages, title: " + title);

        // 更新缓存（只在有内容时更新）
        if (!messages.isEmpty()) {
            synchronized (chatMessages) {
                chatMessages.clear();
                chatMessages.addAll(messages);
                if (!title.isEmpty()) {
                    currentChatTitle = title;
                }
            }
        }

        rootNode.recycle();
    }

    /**
     * 递归遍历节点树，收集文本内容
     */
    private void traverseNode(AccessibilityNodeInfo node, List<String> messages) {
        if (node == null) return;

        // 跳过输入框和工具栏（避免把自己的草稿也读进去）
        String viewId = node.getViewIdResourceName();
        if (viewId != null) {
            String lowerViewId = viewId.toLowerCase();
            for (String keyword : SKIP_ID_KEYWORDS) {
                if (lowerViewId.contains(keyword)) return;
            }
        }

        // 跳过不可见节点
        if (!node.isVisibleToUser()) {
            // 仍然遍历子节点（父节点可能不可见但子节点可见）
        }

        if (node.getText() != null) {
            String text = node.getText().toString().trim();
            // 过滤掉太短的文本（时间戳、表情等）
            // 时间格式：12:34 或 昨天 12:34 等
            if (text.length() > 1
                    && !text.matches("\\d{1,2}:\\d{2}")
                    && !text.matches("\\d{4}-\\d{2}-\\d{2}")
                    && !text.equals("微信")
                    && !text.equals("WeChat")) {
                // 避免重复添加
                if (!messages.contains(text)) {
                    messages.add(text);
                }
            }
        }

        for (int i = 0; i < node.getChildCount(); i++) {
            AccessibilityNodeInfo child = node.getChild(i);
            if (child != null) {
                traverseNode(child, messages);
                child.recycle();
            }
        }
    }

    /**
     * 获取当前聊天内容（供 FloatingWindowService 调用）
     */
    public static String getChatContent() {
        synchronized (chatMessages) {
            if (chatMessages.isEmpty()) {
                Log.d(TAG, "getChatContent: chatMessages is empty");
                return null;
            }
            StringBuilder sb = new StringBuilder();
            if (!currentChatTitle.isEmpty()) {
                sb.append("【与 ").append(currentChatTitle).append(" 的对话】\n");
            }
            // 取最近20条消息，避免 token 过多
            int start = Math.max(0, chatMessages.size() - 20);
            for (int i = start; i < chatMessages.size(); i++) {
                sb.append(chatMessages.get(i)).append("\n");
            }
            String result = sb.toString().trim();
            Log.d(TAG, "getChatContent: " + result.substring(0, Math.min(100, result.length())));
            return result;
        }
    }

    /**
     * 判断无障碍服务是否已启动
     */
    public static boolean isRunning() {
        return instance != null;
    }

    @Override
    public void onInterrupt() {
        Log.d(TAG, "onInterrupt");
        instance = null;
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        Log.d(TAG, "onDestroy");
        instance = null;
    }
}
