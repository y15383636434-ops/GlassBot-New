package com.glassbot;

import org.springframework.stereotype.Component;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

@Component
public class ChatManager {
    // Key: 买家名字, Value: 聊天记录列表
    private final Map<String, LinkedList<ChatMessage>> sessions = new ConcurrentHashMap<>();

    // 记录最后活动时间，让最近聊天的排在最上面
    private final Map<String, Long> lastActiveTime = new ConcurrentHashMap<>();

    // 🟢 存入消息 (线程安全)
    public synchronized void addMessage(String type, String sender, String content, String buyerName) {
        String time = new SimpleDateFormat("HH:mm").format(new Date());
        ChatMessage msg = new ChatMessage(type, sender, content, time);

        // 如果 buyerName 为空，归类到 "Unknown"
        if (buyerName == null || buyerName.isEmpty()) buyerName = "Unknown";

        // 初始化列表
        sessions.computeIfAbsent(buyerName, k -> new LinkedList<>());

        LinkedList<ChatMessage> chatList = sessions.get(buyerName);
        chatList.add(msg);

        // 每个买家只保留最近 50 条，防止内存溢出
        if (chatList.size() > 50) chatList.removeFirst();

        // 更新排序时间
        lastActiveTime.put(buyerName, System.currentTimeMillis());
    }

    // 🟢 获取会话列表 (按时间倒序)
    public List<String> getSessionList() {
        List<String> buyers = new ArrayList<>(sessions.keySet());
        // 按时间倒序排列 (最新的在最前)
        buyers.sort((b1, b2) -> Long.compare(lastActiveTime.getOrDefault(b2, 0L), lastActiveTime.getOrDefault(b1, 0L)));
        return buyers;
    }

    // 🟢 获取具体买家的聊天记录
    public synchronized List<ChatMessage> getMessages(String buyer) {
        if (buyer == null || !sessions.containsKey(buyer)) {
            return new ArrayList<>();
        }
        // ⚠️ 关键修改：返回一个副本(Copy)，防止网页读取时报错
        return new ArrayList<>(sessions.get(buyer));
    }
}