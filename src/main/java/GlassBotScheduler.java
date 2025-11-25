import okhttp3.*;
import com.alibaba.fastjson.JSONObject;
import java.util.concurrent.TimeUnit;

public class GlassBotScheduler {

    // Python 地址 (记得用 127.0.0.1)
    private static final String PY_URL = "http://127.0.0.1:8000";

    // Dify 配置
    private static final String DIFY_API_KEY = "app-KKlcGDxz06NERagECHjQEH0F";
    private static final String DIFY_URL = "http://localhost/v1/chat-messages";

    // === 🌟 核心修改：增加超时时间 ===
    private static final OkHttpClient client = new OkHttpClient.Builder()
            .connectTimeout(30, TimeUnit.SECONDS)  // 连接超时：30秒
            .readTimeout(120, TimeUnit.SECONDS)    // 读取超时：120秒 (给 AI 和 浏览器足够的时间)
            .writeTimeout(60, TimeUnit.SECONDS)    // 写入超时：60秒
            .build();

    public static void main(String[] args) {
        System.out.println("🛡️ GlassBot 抗超时模式启动...");

        while (true) {
            try {
                // 休息间隔
                Thread.sleep(5000);
                runCycle();
            } catch (Exception e) {
                // 打印简单的错误信息，不打印堆栈，看着清爽点
                System.err.println("⚠️ 循环等待中: " + e.getMessage());
            }
        }
    }

    private static void runCycle() {
        try {
            // 1. 问 Python
            String scanRes = get(PY_URL + "/scan");

            // 如果 Python 那边还没处理完（比如正在加载网页），get() 会阻塞直到超时
            // 现在我们给了 120秒，足够它跑完流程了

            if (scanRes == null || scanRes.isEmpty()) return;
            JSONObject json = JSONObject.parseObject(scanRes);

            if (json.getBooleanValue("has_new")) {
                String msg = json.getString("msg");
                String buyer = json.getString("buyer");

                System.out.println("\n🔔 收到新消息: [" + msg + "]");

                // 2. 问 Dify
                System.out.println("🧠 AI 正在思考 (可能需要几十秒)...");
                String reply = callDify(msg, buyer);
                System.out.println("💡 AI 回复: " + reply);

                if (!reply.startsWith("Error")) {
                    // 3. 发送
                    post(PY_URL + "/send", reply);
                    System.out.println("✅ 发送完成！");
                }
            } else {
                System.out.print("."); // 心跳
            }

        } catch (Exception e) {
            System.out.println("\n❌ 发生错误: " + e.getMessage());
        }
    }

    // Dify 调用 (保持不变)
    private static String callDify(String query, String user) {
        try {
            JSONObject body = new JSONObject();
            body.put("inputs", new JSONObject());
            body.put("query", query);
            body.put("response_mode", "blocking");
            body.put("user", user);

            RequestBody requestBody = RequestBody.create(body.toJSONString(), MediaType.get("application/json"));
            Request request = new Request.Builder()
                    .url(DIFY_URL)
                    .header("Authorization", "Bearer " + DIFY_API_KEY)
                    .header("Content-Type", "application/json")
                    .post(requestBody)
                    .build();

            try (Response response = client.newCall(request).execute()) {
                if (!response.isSuccessful()) return "Error: " + response.code();
                String resStr = response.body().string();
                return JSONObject.parseObject(resStr).getString("answer");
            }
        } catch (Exception e) {
            return "Error: " + e.getMessage();
        }
    }

    // 工具方法
    private static void post(String url, String text) throws Exception {
        JSONObject json = new JSONObject();
        json.put("message", text);
        RequestBody body = RequestBody.create(json.toJSONString(), MediaType.get("application/json"));
        client.newCall(new Request.Builder().url(url).post(body).build()).execute().close();
    }
    private static String get(String url) throws Exception {
        return client.newCall(new Request.Builder().url(url).build()).execute().body().string();
    }
}