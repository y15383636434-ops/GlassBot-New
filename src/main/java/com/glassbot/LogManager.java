package com.glassbot;

import org.springframework.stereotype.Component;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.LinkedList;
import java.util.List;

/**
 * 负责把控制台日志存起来，发给前端看
 */
@Component
public class LogManager {
    // 只保留最近 100 条日志
    private static final int MAX_LOGS = 100;
    private final LinkedList<String> logs = new LinkedList<>();

    public synchronized void addLog(String content) {
        String time = new SimpleDateFormat("HH:mm:ss").format(new Date());
        String logEntry = "[" + time + "] " + content;

        // 1. 打印到 IDEA 控制台 (方便调试)
        System.out.println(content);

        // 2. 存入内存 (给网页看)
        logs.addFirst(logEntry);
        if (logs.size() > MAX_LOGS) {
            logs.removeLast();
        }
    }

    public synchronized List<String> getLogs() {
        return logs;
    }
}