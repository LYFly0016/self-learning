package com.cloud.houseprice.site;

import java.util.List;

/**
 * 学习板块元数据。
 */
public record SiteSection(
        String key,
        String title,
        String subtitle,
        String description,
        String icon,
        List<String> topics,
        String demoUrl) {
}
