package com.cloud.houseprice.site;

import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 个人学习站的四个学习板块。
 */
@Component
public class SiteSections {

    private final Map<String, SiteSection> sections =
            new LinkedHashMap<>();

    public SiteSections() {
        add(new SiteSection(
                "android",
                "安卓 Framework",
                "Android Framework",
                "从系统启动、Binder 到 AMS/PMS/WMS，梳理 Android 系统框架的核心链路。",
                "◈",
                List.of("Binder", "SystemServer", "AMS", "PMS", "WMS", "HAL"),
                null
        ));

        add(new SiteSection(
                "ai",
                "AI 学习",
                "AI Engineering",
                "LLM 基础、RAG、Agent、模型评测与工程化实践。",
                "✦",
                List.of("LLM", "Prompt", "RAG", "Agent", "Eval"),
                null
        ));

        add(new SiteSection(
                "cloud",
                "云端开发",
                "Cloud Development",
                "Linux、阿里云、Spring Boot、Docker、Nginx 与 CI/CD 的完整实践。",
                "☁",
                List.of("Linux", "ECS", "RDS", "Docker", "Nginx", "HTTPS"),
                "/cloud/house-price/index.html"
        ));

        add(new SiteSection(
                "others",
                "其他",
                "Notes & Tools",
                "学习方法、工具链、读书笔记和零散思考。",
                "✳",
                List.of("工具", "效率", "读书", "方法论"),
                null
        ));
    }

    private void add(SiteSection section) {
        sections.put(section.key(), section);
    }

    public Optional<SiteSection> find(String key) {
        return Optional.ofNullable(sections.get(key));
    }

    public Collection<SiteSection> all() {
        return Collections.unmodifiableCollection(sections.values());
    }
}
