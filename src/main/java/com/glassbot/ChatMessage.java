package com.glassbot;

public class ChatMessage {
    public String type;    // "recv" (接收) 或 "send" (发送)
    public String sender;  // 发送者名字
    public String content; // 聊天内容
    public String time;    // 时间

    public ChatMessage(String type, String sender, String content, String time) {
        this.type = type;
        this.sender = sender;
        this.content = content;
        this.time = time;
    }
}