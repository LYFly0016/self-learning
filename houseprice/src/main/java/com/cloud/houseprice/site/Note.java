package com.cloud.houseprice.site;

import java.time.LocalDate;
import java.util.List;

/**
 * 一篇 Markdown 笔记。
 */
public record Note(
        String section,
        String sectionTitle,
        String slug,
        String title,
        LocalDate date,
        String summary,
        List<String> tags,
        String html) {

    public String url() {
        return "/notes/" + section + "/" + slug;
    }
}
