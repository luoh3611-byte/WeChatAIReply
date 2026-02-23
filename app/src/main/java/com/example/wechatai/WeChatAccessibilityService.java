package com.example.wechatai;

import android.accessibilityservice.AccessibilityService;
import android.content.Intent;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;

import java.util.ArrayList;
import java.util.List;

/**
 * 无障碍服务：监控微信聊天界面，提取聊天内容
 */
public class WeChatAccessibilityService extends AccessibilityService {

    // 静态实例，供其他组件访问
    private static WeChatAccessibilityService instance;

    // 当前聊天内容缓存
    private static final List<String> chatMessages = new ArrayList<>();
    private static String currentChatTitle = "";

    // 微信聊天列表的 resource-id 关键字
    private static final String WECHAT_CHAT_LIST_ID = "com.tencent.mm:id/b4z";
    private static final String WECHAT_MSG_CONTENT_ID = "com.tencent.mm:id/b4y";
    // 微信聊天标题栏
    private static final String WECHAT_TITLE_ID = "com.tencent.mm:id/j6";

    @Override
    public void onServiceConnected() {
        super.onServiceConnected();
        instance = this;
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
     * 从当前窗口提取聊天内容
     */
    private void extractChatContent() {
        AccessibilityNodeInfo rootNode = getRootInActiveWindow();
        if (rootNode == null) return;

        List<String> messages = new ArrayList<>();
        String title = "";

        // 尝试获取聊天标题（联系人名称）
        List<AccessibilityNodeInfo> titleNodes = rootNode.findAccessibilityNodeInfosByViewId(WECHAT_TITLE_ID);
        if (titleNodes != null && !titleNodes.isEmpty()) {
            AccessibilityNodeInfo titleNode = titleNodes.get(0);
            if (titleNode.getText() != null) {
                title = titleNode.getText().toString();
            }
        }

        // 尝试通过 resource-id 获取消息列表
        List<AccessibilityNodeInfo> msgNodes = rootNode.findAccessibilityNodeInfosByViewId(WECHAT_MSG_CONTENT_ID);
        if (msgNodes != null && !msgNodes.isEmpty()) {
            for (AccessibilityNodeInfo node : msgNodes) {
                if (node.getText() != null) {
                    String text = node.getText().toString().trim();
                    if (!text.isEmpty()) {
                        messages.add(text);
                    }
                }
            }
        }

        // 如果 resource-id 方式没找到，用递归遍历方式兜底
        if (messages.isEmpty()) {
            traverseNode(rootNode, messages);
        }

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

        // 跳过输入框（避免把自己的草稿也读进去）
        String viewId = node.getViewIdResourceName();
        if (viewId != null && viewId.contains("input")) return;

        if (node.getText() != null) {
            String text = node.getText().toString().trim();
            // 过滤掉太短的文本（时间戳、表情等）
            if (text.length() > 1 && !text.matches("\\d{1,2}:\\d{2}")) {
                messages.add(text);
            }
        }

        for (int i = 0; i < node.getChildCount(); i++) {
            AccessibilityNodeInfo child = node.getChild(i);
            traverseNode(child, messages);
            if (child != null) child.recycle();
        }
    }

    /**
     * 获取当前聊天内容（供 FloatingWindowService 调用）
     */
    public static String getChatContent() {
        synchronized (chatMessages) {
            if (chatMessages.isEmpty()) return null;
            StringBuilder sb = new StringBuilder();
            if (!currentChatTitle.isEmpty()) {
                sb.append("【与 ").append(currentChatTitle).append(" 的对话】\n");
            }
            // 取最近20条消息，避免 token 过多
            int start = Math.max(0, chatMessages.size() - 20);
            for (int i = start; i < chatMessages.size(); i++) {
                sb.append(chatMessages.get(i)).append("\n");
            }
            return sb.toString().trim();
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
        instance = null;
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        instance = null;
    }
}
