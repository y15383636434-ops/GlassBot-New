package com.glassbot;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
public class GlassBotApplication {
    public static void main(String[] args) {
        SpringApplication.run(GlassBotApplication.class, args);
        System.out.println("🚀 GlassBot 后端服务已启动，端口: 8080");
    }
}