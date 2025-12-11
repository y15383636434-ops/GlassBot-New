package com.glassbot;

import com.alibaba.fastjson2.JSONObject;
import okhttp3.*;

import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;

public class GlassBotScheduler {

    // ===================== 核心配置区 =====================

    // 1. Python 机器人的地址 (本地)
    private static final String PY_URL = "http://127.0.0.1:8000";

    // 2. 🔴 Dify 云端 Key (请确认你的 Key 是否正确)
    private static final String DIFY_API_KEY = "Bearer app-kLlC7zvYrqNOKF8jEn3xygYO";

    // 3. 🔴 Dify 云端地址
    private static final String DIFY_URL = "https://api.dify.ai/v1/chat-messages";

    // ====================================================

    // 实例化阿里业务服务 (透视眼)
    private static final AlibabaService aliService = new AlibabaService();

    // HTTP 客户端配置
    private static final OkHttpClient client = new OkHttpClient.Builder()
            .connectTimeout(30, TimeUnit.SECONDS) // 连接超时
            .readTimeout(120, TimeUnit.SECONDS)   // 读取超时 (AI 思考比较慢)
            .writeTimeout(60, TimeUnit.SECONDS)
            .build();

    public static void main(String[] args) {
        System.out.println("========================================");
        System.out.println("☁️ GlassBot 智能数字员工 (最终修复版) 已启动");
        System.out.println("🔑 Key: " + DIFY_API_KEY.substring(0, 15) + "******");
        System.out.println("📡 Dify: " + DIFY_URL);
        System.out.println("========================================");

        // 7x24小时死循环
        while (true) {
            try {
                runCycle();
                // 每次循环休息 3 秒 (防止刷屏)
                Thread.sleep(3000);
            } catch (Exception e) {
                // 忽略循环中的等待中断错误
            }
        }
    }

    private static void runCycle() {
        try {
            // Step 1: 问 Python 有没有新消息
            String scanRes = get(PY_URL + "/scan");

            // 如果 Python 还没准备好，跳过
            if (scanRes == null || scanRes.isEmpty() || scanRes.contains("error")) return;

            JSONObject json = JSONObject.parseObject(scanRes);

            // Step 2: 如果发现新消息
            if (json.getBooleanValue("has_new")) {
                String msg = json.getString("msg");
                String buyer = json.getString("buyer");

                System.out.println("\n🔔 === 收到客户消息 ===");
                System.out.println("👤 客户: " + buyer);
                System.out.println("💬 内容: " + msg);

                // ==========================================
                // 🟢 核心：去阿里查单
                // ==========================================
                String contextData = aliService.searchOrderContext(msg);

                if (contextData != null) {
                    System.out.println("✅ [系统注入] 查到订单数据，正在喂给 AI...");
                } else {
                    System.out.println("⚪ [系统注入] 无订单信息，进行普通闲聊...");
                }

                // Step 3: 请求云端 Dify
                System.out.println("🧠 AI 正在思考中...");
                String reply = callDify(msg, buyer, contextData);

                System.out.println("💡 AI 最终回复: [" + reply + "]");

                // Step 4: 发送回复给 Python
                if (reply != null && !reply.isEmpty() && !reply.startsWith("Error")) {
                    System.out.println("📤 正在指挥 Python 发送...");
                    post(PY_URL + "/send", reply);
                    System.out.println("✅ 回复指令已发出");
                } else {
                    System.err.println("❌ AI 回复为空，不发送。");
                }
            } else {
                System.out.print("."); // 心跳
            }

        } catch (Exception e) {
            if (e.getMessage() != null && e.getMessage().contains("Failed to connect")) {
                System.out.println("\n⚠️ 无法连接 Python (127.0.0.1:8000)，请检查 Python 是否运行！");
            } else {
                e.printStackTrace();
            }
        }
    }

    /**
     * 调用 Dify 接口
     */
    private static String callDify(String query, String user, String contextData) {
        try {
            JSONObject body = new JSONObject();

            // 构建 inputs 参数 (对应 Dify 里的变量)
            Map<String, Object> inputs = new HashMap<>();
            if (contextData != null) {
                inputs.put("order_context", contextData);
            }
            body.put("inputs", inputs);

            body.put("query", query);
            body.put("response_mode", "blocking");
            body.put("user", user);

            RequestBody requestBody = RequestBody.create(
                    body.toJSONString(),
                    MediaType.parse("application/json")
            );

            Request request = new Request.Builder()
                    .url(DIFY_URL)
                    .header("Authorization", DIFY_API_KEY) // 注意 Key 前面要带 Bearer
                    .header("Content-Type", "application/json")
                    .post(requestBody)
                    .build();

            try (Response response = client.newCall(request).execute()) {
                String resStr = response.body().string();

                if (!response.isSuccessful()) {
                    System.err.println("🔥 Dify 报错: " + response.code() + " " + resStr);
                    return "Error: " + response.code();
                }

                JSONObject resJson = JSONObject.parseObject(resStr);
                String rawAnswer = resJson.getString("answer");

                // 🟢 核心功能：过滤 <think> 标签 (针对 DeepSeek/Gemini 等推理模型)
                if (rawAnswer != null) {
                    // 使用正则删掉 <think>...</think> 之间的内容
                    String cleanAnswer = rawAnswer.replaceAll("(?s)<think>.*?</think>", "").trim();
                    // 如果过滤后没词了(只在思考)，就返回原话避免空回复
                    return cleanAnswer.isEmpty() ? rawAnswer : cleanAnswer;
                }
                return "";
            }

        } catch (Exception e) {
            return "Error: 网络连接失败 " + e.getMessage();
        }
    }

    /**
     * 发送 POST 请求给 Python (已修复参数名问题)
     */
    private static void post(String url, String text) throws Exception {
        JSONObject json = new JSONObject();

        // 🟢🟢🟢 重点修正：这里的 key 必须叫 "message"，对应 Python 的 SendRequest 类
        json.put("message", text);

        RequestBody body = RequestBody.create(json.toJSONString(), MediaType.parse("application/json"));

        // 发送并立即关闭，释放资源
        try (Response response = client.newCall(new Request.Builder().url(url).post(body).build()).execute()) {
            if (!response.isSuccessful()) {
                System.err.println("❌ Python 拒收消息，错误码: " + response.code());
            }
        }
    }

    /**
     * 发送 GET 请求给 Python
     */
    private static String get(String url) throws Exception {
        Request request = new Request.Builder().url(url).build();
        try (Response response = client.newCall(request).execute()) {
            return response.body().string();
        }
    }
} 