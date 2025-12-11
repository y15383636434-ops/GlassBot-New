package com.glassbot;

import com.alibaba.fastjson2.JSONObject;
import okhttp3.*;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

@Service
public class BotService {

    // ================= 配置区 =================
    // Dify 配置
    private static final String DIFY_API_KEY = "Bearer app-kLlC7zvYrqNOKF8jEn3xygYO";
    private static final String DIFY_URL = "https://api.dify.ai/v1/chat-messages";
    // =========================================

    private final LogManager logManager;
    private final ChatManager chatManager;
    private final SystemConfig systemConfig; // 动态配置 Python 地址
    private final AlibabaService aliService = new AlibabaService();

    // 🟢 修改 1：默认状态设为 true (自动运行)
    private final AtomicBoolean isRunning = new AtomicBoolean(true);
    private Thread botThread;

    private static final OkHttpClient client = new OkHttpClient.Builder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(120, TimeUnit.SECONDS) // 给 AI 足够的思考时间
            .writeTimeout(60, TimeUnit.SECONDS)
            .build();

    // 构造函数注入
    public BotService(LogManager logManager, ChatManager chatManager, SystemConfig systemConfig) {
        this.logManager = logManager;
        this.chatManager = chatManager;
        this.systemConfig = systemConfig;

        // 🟢 修改 2：构造函数执行完，立刻启动循环线程！
        // 这样不用网页点击，程序启动即开始工作
        logManager.addLog("🚀 系统启动，自动开启机器人线程...");
        startLoop();
    }

    // 启动/停止控制 (网页按钮依然有效)
    public void setRunning(boolean run) {
        if (run && !isRunning.get()) {
            isRunning.set(true);
            startLoop();
            logManager.addLog("▶️ 机器人引擎已启动...");
        } else if (!run) {
            isRunning.set(false);
            logManager.addLog("⏸️ 机器人已收到暂停指令...");
        }
    }

    public boolean isRunning() {
        return isRunning.get();
    }

    private void startLoop() {
        if (botThread != null && botThread.isAlive()) return;

        botThread = new Thread(() -> {
            logManager.addLog("✅ 后台监听线程已就绪");
            while (isRunning.get()) {
                try {
                    runCycle();
                    // 轮询间隔 3 秒
                    Thread.sleep(3000);
                } catch (Exception e) {
                    logManager.addLog("❌ 循环异常: " + e.getMessage());
                    // 防止死循环刷屏报错，出错后多睡会儿
                    try { Thread.sleep(5000); } catch (InterruptedException ig) {}
                }
            }
            logManager.addLog("🛑 线程已完全停止");
        });
        botThread.start();
    }

    // 🔥 核心业务逻辑
    private void runCycle() {
        try {
            // 1. 问 Python (使用动态 IP)
            String scanRes = get("/scan");

            // 如果连接不上或返回空，直接跳过
            if (scanRes == null || scanRes.isEmpty() || scanRes.contains("error")) return;

            JSONObject json = JSONObject.parseObject(scanRes);

            if (json.getBooleanValue("has_new")) {
                String msg = json.getString("msg");
                // 🛡️ 获取买家名，如果没有则给默认值
                String buyer = json.getString("buyer");
                if (buyer == null || buyer.isEmpty()) buyer = "Unknown Buyer";

                logManager.addLog("🔔 收到: [" + buyer + "] " + msg);

                // 🟢 存入聊天记录 (SessionID = buyer)
                chatManager.addMessage("recv", buyer, msg, buyer);

                // 2. 查单 (透视眼)
                String contextData = aliService.searchOrderContext(msg);
                if (contextData != null) {
                    logManager.addLog("✅ 查到订单数据，注入 AI");
                }

                // 3. 呼叫 Dify (大脑)
                logManager.addLog("🧠 AI 思考中...");
                String reply = callDify(msg, buyer, contextData);

                // 4. 发送回复
                if (reply != null && !reply.isEmpty() && !reply.startsWith("Error")) {
                    logManager.addLog("💡 AI 准备回复: " + (reply.length() > 20 ? reply.substring(0, 20) + "..." : reply));

                    post("/send", reply, buyer);

                    // 🟢 存入聊天记录 (显示为机器人发的)
                    chatManager.addMessage("send", "GlassBot", reply, buyer);

                    logManager.addLog("📤 发送成功");
                } else {
                    logManager.addLog("⚠️ AI 回复为空或出错，跳过发送");
                }
            }
        } catch (Exception e) {
            logManager.addLog("❌ 流程错误: " + e.getMessage());
            e.printStackTrace();
        }
    }

    // 手动发送接口 (供 Controller 人工回复调用)
    public void sendToPython(String msg, String buyer) { // 增加参数
        try {
            post("/send", msg, buyer); // ✅ 传入 buyer
        } catch (Exception e) {
            logManager.addLog("❌ 发送失败: " + e.getMessage());
        }
    }

    // --- Dify 调用 ---
    private String callDify(String query, String user, String contextData) {
        try {
            JSONObject body = new JSONObject();

            // 构造 inputs
            Map<String, Object> inputs = new HashMap<>();
            if (contextData != null) inputs.put("order_context", contextData);
            body.put("inputs", inputs);

            body.put("query", query);
            body.put("response_mode", "blocking");
            body.put("user", user);

            RequestBody requestBody = RequestBody.create(body.toJSONString(), MediaType.parse("application/json"));
            Request request = new Request.Builder()
                    .url(DIFY_URL)
                    .header("Authorization", DIFY_API_KEY) // Key 里面已经带了 Bearer
                    .header("Content-Type", "application/json")
                    .post(requestBody)
                    .build();

            try (Response response = client.newCall(request).execute()) {
                String resStr = response.body().string();
                if (!response.isSuccessful()) return "Error: " + response.code();

                JSONObject resJson = JSONObject.parseObject(resStr);
                String rawAnswer = resJson.getString("answer");

                // 🟢 核心功能：过滤 <think> 标签 (针对 DeepSeek/Gemini 等推理模型)
                if (rawAnswer != null) {
                    String cleanAnswer = rawAnswer.replaceAll("(?s)<think>.*?</think>", "").trim();
                    return cleanAnswer.isEmpty() ? rawAnswer : cleanAnswer;
                }
                return "";
            }
        } catch (Exception e) {
            return "Error: " + e.getMessage();
        }
    }

    // --- HTTP 工具 (支持动态配置) ---
    private String get(String path) throws IOException {
        String url = path;
        // 拼接 SystemConfig 里的 IP (默认 http://127.0.0.1:8000)
        if (path.startsWith("/")) {
            url = systemConfig.pyUrl + path;
        }
        Request request = new Request.Builder().url(url).build();
        try (Response response = client.newCall(request).execute()) {
            return response.body() != null ? response.body().string() : "";
        }
    }

    // ✅ 修改方法签名，增加 String buyer
    private void post(String path, String text, String buyer) throws IOException {
        String url = path;
        if (path.startsWith("/")) {
            url = systemConfig.pyUrl + path;
        }

        JSONObject json = new JSONObject();
        json.put("message", text);
        // ✅ 新增：把买家名字传给 Python，让它去搜
        json.put("buyer", buyer);

        RequestBody body = RequestBody.create(json.toJSONString(), MediaType.parse("application/json"));
        client.newCall(new Request.Builder().url(url).post(body).build()).execute();
    }}
