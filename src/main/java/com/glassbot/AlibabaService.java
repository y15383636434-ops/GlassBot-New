package com.glassbot;

import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONArray;
import com.alibaba.fastjson2.JSONObject;
import okhttp3.*;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class AlibabaService {

    // ================= 配置区 =================
    private static final String APP_KEY = "504812";
    private static final String APP_SECRET = "a118be82eb6e88f34cdf204b3672cb48";
    // ⚠️ 你的 Token (如果过期了记得重新获取)
    private static final String ACCESS_TOKEN = "50000700c03uVsX1b45cf420woraaaltclRbtTfecdp6mwuCojQHvDTwIgzNRC8i2Htp";
    // 国际站专用网关
    private static final String GATEWAY = "https://open-api.alibaba.com/router/rest";
    // =========================================

    private final OkHttpClient httpClient = new OkHttpClient();
    // 正则：匹配 TM 开头的单号 或 10位以上纯数字
    private static final Pattern ORDER_REGEX = Pattern.compile("(TM\\d{6,})|(\\d{10,})", Pattern.CASE_INSENSITIVE);

    /**
     * 对外核心接口：输入聊天内容，返回结构化的订单信息
     */
    public String searchOrderContext(String userMessage) {
        // 1. 提取单号
        Matcher matcher = ORDER_REGEX.matcher(userMessage);
        if (!matcher.find()) return null; // 没单号，返回空

        String orderId = matcher.group(0);
        System.out.println("🕵️ [系统] 检测到订单号 " + orderId + "，正在查询阿里后台...");

        try {
            // 2. 发起查询
            String jsonBody = doRequest(orderId);

            // 3. 解析结果 (把 JSON 变成人话)
            if (jsonBody != null) {
                return parseOrderJson(orderId, jsonBody);
            }

        } catch (Exception e) {
            e.printStackTrace();
        }
        return null;
    }

    // 发送 HTTP 请求 (封装好的底层逻辑)
    private String doRequest(String orderId) throws Exception {
        Map<String, String> params = new TreeMap<>();
        params.put("app_key", APP_KEY);
        params.put("method", "alibaba.seller.order.get");
        params.put("session", ACCESS_TOKEN);
        params.put("timestamp", new SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(new Date()));
        params.put("format", "json");
        params.put("v", "2.0");
        params.put("sign_method", "md5");
        params.put("e_trade_id", orderId); // 关键参数

        String sign = signTopRequest(params, APP_SECRET);
        params.put("sign", sign);

        FormBody.Builder bodyBuilder = new FormBody.Builder();
        for (Map.Entry<String, String> entry : params.entrySet()) {
            bodyBuilder.add(entry.getKey(), entry.getValue());
        }

        Request request = new Request.Builder().url(GATEWAY).post(bodyBuilder.build()).build();
        try (Response response = httpClient.newCall(request).execute()) {
            if (response.isSuccessful() && response.body() != null) {
                return response.body().string();
            }
        }
        return null;
    }

    // 解析 JSON 逻辑 (这是 AI 的"眼睛")
    // 解析 JSON 逻辑 (这是 AI 的"眼睛")
    private String parseOrderJson(String orderId, String jsonBody) {
        try {
            JSONObject root = JSON.parseObject(jsonBody);

            // 检查报错
            if (root.containsKey("error_response")) {
                String msg = root.getJSONObject("error_response").getString("sub_msg");
                System.err.println("❌ 查询失败: " + msg);
                return null;
            }

            // 获取核心数据节点
            if (!root.containsKey("alibaba_seller_order_get_response")) return null;
            JSONObject value = root.getJSONObject("alibaba_seller_order_get_response").getJSONObject("value");
            if (value == null) return null;

            // --- 1. 提取基础信息 ---
            String status = value.getString("trade_status"); // 状态

            // 提取金额 (防止空指针)
            String amountStr = "Unknown";
            if (value.containsKey("total_amount")) {
                JSONObject total = value.getJSONObject("total_amount");
                amountStr = total.getString("amount") + " " + total.getString("currency");
            }

            // 提取买家
            String buyerName = "Unknown";
            if (value.containsKey("buyer")) {
                buyerName = value.getJSONObject("buyer").getString("full_name");
            }

            // 提取国家
            String country = "Unknown";
            if (value.containsKey("shipping_address")) {
                country = value.getJSONObject("shipping_address").getString("country");
            }

            // 提取商品
            String productName = "Unknown Product";
            if (value.containsKey("order_products")) {
                JSONArray products = value.getJSONObject("order_products").getJSONArray("trade_ecology_order_product");
                if (products != null && !products.isEmpty()) {
                    productName = products.getJSONObject(0).getString("name");
                }
            }

            // --- 2. 🌟 新增：提取物流信息 (只有发货后才有) ---
            String logisticsInfo = "暂无 (未发货)";
            // 检查 logistics_list 数组
            if (value.containsKey("logistics_list")) {
                JSONArray logs = value.getJSONArray("logistics_list");
                if (logs != null && !logs.isEmpty()) {
                    // 取第一条物流信息
                    JSONObject log = logs.getJSONObject(0);
                    String logNo = log.getString("logistics_no"); // 运单号
                    String carrier = log.getString("logistics_company_name"); // 物流公司
                    logisticsInfo = String.format("已发货，物流商: %s，追踪号: %s", carrier, logNo);
                }
            }

            // --- 3. 组装成给 AI 看的提示词 ---
            StringBuilder sb = new StringBuilder();
            sb.append("【系统后台数据】\n");
            sb.append("- 订单号: ").append(orderId).append("\n");
            sb.append("- 买家: ").append(buyerName).append(" (来自 ").append(country).append(")\n");
            sb.append("- 当前状态: ").append(status).append("\n");
            sb.append("- 订单金额: ").append(amountStr).append("\n");
            sb.append("- 购买商品: ").append(productName).append("...\n");
            sb.append("- 物流进度: ").append(logisticsInfo).append("\n"); // 把物流加进去了

            // 给 AI 的指令
            sb.append("\n# 指令:\n");
            sb.append("1. 如果状态是 unpay，请礼貌催付。\n");
            sb.append("2. 如果有物流追踪号，请直接告诉客户单号和物流商。\n");
            sb.append("3. 如果状态是 wait_send，请安抚客户正在安排发货。");

            return sb.toString();

        } catch (Exception e) {
            System.err.println("解析 JSON 出错: " + e.getMessage());
            // 为了不让程序崩，返回一个基础信息
            return "【系统数据】已查询到订单 " + orderId + "，但解析详情失败，请人工介入。";
        }
    }

    // 签名算法
    private static String signTopRequest(Map<String, String> params, String secret) {
        StringBuilder sb = new StringBuilder(secret);
        for (Map.Entry<String, String> entry : params.entrySet()) {
            sb.append(entry.getKey()).append(entry.getValue());
        }
        sb.append(secret);
        return md5(sb.toString()).toUpperCase();
    }

    private static String md5(String input) {
        try {
            MessageDigest md = MessageDigest.getInstance("MD5");
            byte[] bytes = md.digest(input.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder();
            for (byte b : bytes) {
                String h = Integer.toHexString(b & 0xFF);
                if (h.length() == 1) hex.append("0");
                hex.append(h);
            }
            return hex.toString();
        } catch (Exception e) { throw new RuntimeException(e); }
    }

    // 测试入口
    public static void main(String[] args) {
        AlibabaService service = new AlibabaService();
        // 模拟用户问话
        String result = service.searchOrderContext("Please check my order 283826086501024008 status");
        System.out.println(result);
    }
}