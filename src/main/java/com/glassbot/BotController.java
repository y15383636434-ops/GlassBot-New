package com.glassbot;

import org.springframework.web.bind.annotation.*;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api")
@CrossOrigin(origins = "*")
public class BotController {

    private final BotService botService;
    private final LogManager logManager;
    private final ChatManager chatManager;
    private final SystemConfig systemConfig;

    public BotController(BotService botService, LogManager logManager, ChatManager chatManager, SystemConfig systemConfig) {
        this.botService = botService;
        this.logManager = logManager;
        this.chatManager = chatManager;
        this.systemConfig = systemConfig;
    }

    // 1. 获取日志
    @GetMapping("/logs")
    public List<String> getLogs() {
        return logManager.getLogs();
    }

    // 2. 获取状态
    @GetMapping("/status")
    public Map<String, Object> getStatus() {
        return Map.of("running", botService.isRunning());
    }

    // 3. 开关机器人
    @PostMapping("/toggle")
    public void toggle(@RequestParam boolean run) {
        botService.setRunning(run);
    }

    // 4. 获取会话列表 (左侧人名列表)
    @GetMapping("/sessions")
    public List<String> getSessions() {
        return chatManager.getSessionList();
    }

    // 5. 获取特定买家的聊天记录
    @GetMapping("/chats")
    public List<ChatMessage> getChats(@RequestParam(required = false) String buyer) {
        // 如果前端没传名字，默认取列表里的第一个人（最近联系人）
        if (buyer == null || buyer.isEmpty() || "null".equals(buyer)) {
            List<String> list = chatManager.getSessionList();
            if (!list.isEmpty()) {
                buyer = list.get(0);
            }
        }
        return chatManager.getMessages(buyer);
    }

    // 6. 获取配置
    @GetMapping("/config")
    public SystemConfig getConfig() {
        return systemConfig;
    }

    // 7. 保存配置
    @PostMapping("/config")
    public void updateConfig(@RequestBody SystemConfig newConfig) {
        this.systemConfig.difyKey = newConfig.difyKey;
        this.systemConfig.pyUrl = newConfig.pyUrl;
        logManager.addLog("⚙️ 配置已更新");
    }

    // 8. 人工发送消息 (核心修复)
    @PostMapping("/send_manual")
    public void sendManual(@RequestParam String msg, @RequestParam(required = false) String buyer) {
        try {
            // 1. 指挥 Python 发送 (注意：Python 只能发给当前打开的窗口)
            if (buyer == null || buyer.isEmpty()) buyer = "Unknown";
            botService.sendToPython(msg, buyer);

            // 2. 关键点：把这条消息存入 ChatManager，这样前端聊天框才能看到自己发的话！
            if (buyer == null || buyer.isEmpty()) buyer = "Unknown";
            chatManager.addMessage("send", "人工客服", msg, buyer);

            logManager.addLog("👨‍💻 人工给 [" + buyer + "] 发送: " + msg);

        } catch (Exception e) {
            e.printStackTrace();
            logManager.addLog("❌ 发送失败: " + e.getMessage());
        }
    }
}