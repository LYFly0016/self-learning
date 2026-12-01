package com.cloud.houseprice.site;

import jakarta.annotation.PostConstruct;

import org.commonmark.Extension;
import org.commonmark.ext.gfm.tables.TablesExtension;
import org.commonmark.node.Node;
import org.commonmark.parser.Parser;
import org.commonmark.renderer.html.HtmlRenderer;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 读取 classpath:notes/{section}/*.md，解析 front matter 并渲染 Markdown。
 *
 * <p>front matter 示例：</p>
 * <pre>
 * ---
 * title: SSH 远程登录
 * date: 2026-08-04
 * summary: SSH 登录与常用配置
 * tags: linux,ssh
 * ---
 * </pre>
 */
@Service
public class NoteService {

    private static final Logger log =
            LoggerFactory.getLogger(NoteService.class);

    private final SiteSections sections;
    private final Parser parser;
    private final HtmlRenderer renderer;

    private final Map<String, Note> noteIndex = new LinkedHashMap<>();

    private List<Note> notes = List.of();

    public NoteService(SiteSections sections) {
        this.sections = sections;

        List<Extension> extensions = List.of(
                TablesExtension.create());

        this.parser = Parser.builder()
                .extensions(extensions)
                .build();

        this.renderer = HtmlRenderer.builder()
                .extensions(extensions)
                .build();
    }

    @PostConstruct
    public void loadNotes() {
        PathMatchingResourcePatternResolver resolver =
                new PathMatchingResourcePatternResolver();

        List<Note> loaded = new ArrayList<>();

        for (SiteSection section : sections.all()) {
            Resource[] resources;

            try {
                resources = resolver.getResources(
                        "classpath*:notes/" + section.key() + "/*.md");
            } catch (IOException e) {
                log.warn("读取板块 {} 的笔记失败", section.key(), e);
                continue;
            }

            for (Resource resource : resources) {
                String filename = resource.getFilename();

                if (filename == null || !filename.endsWith(".md")) {
                    continue;
                }

                String slug = filename.substring(
                        0, filename.length() - 3);

                try {
                    String raw = new String(
                            resource.getInputStream().readAllBytes(),
                            StandardCharsets.UTF_8);

                    Note note = parse(section, slug, raw);

                    loaded.add(note);
                    noteIndex.put(
                            section.key() + "/" + slug, note);

                } catch (IOException e) {
                    log.warn("读取笔记 {} 失败", resource, e);
                }
            }
        }

        loaded.sort(Comparator
                .comparing(Note::date)
                .reversed()
                .thenComparing(Note::title));

        this.notes = List.copyOf(loaded);

        log.info("Loaded {} markdown notes for personal site",
                notes.size());
    }

    public List<Note> all() {
        return notes;
    }

    public List<Note> bySection(String section) {
        return notes.stream()
                .filter(note -> note.section().equals(section))
                .toList();
    }

    public Optional<Note> find(String section, String slug) {
        return Optional.ofNullable(
                noteIndex.get(section + "/" + slug));
    }

    public List<Note> latest(int limit) {
        return notes.stream()
                .limit(Math.max(0, limit))
                .toList();
    }

    public long total() {
        return notes.size();
    }

    public Map<String, Long> counts() {
        Map<String, Long> counts = new LinkedHashMap<>();

        sections.all().forEach(section ->
                counts.put(section.key(), 0L));

        notes.forEach(note ->
                counts.merge(note.section(), 1L, Long::sum));

        return counts;
    }

    private Note parse(
            SiteSection section, String slug, String raw) {

        String normalized = raw
                .replace("\r\n", "\n")
                .replace("\r", "\n");

        if (normalized.startsWith("﻿")) {
            normalized = normalized.substring(1);
        }

        Map<String, String> meta = new HashMap<>();
        String content = normalized;

        if (normalized.startsWith("---\n")) {
            int end = normalized.indexOf("\n---\n", 4);

            if (end > 0) {
                String frontMatter =
                        normalized.substring(4, end);

                for (String line : frontMatter.split("\n")) {
                    int separator = line.indexOf(':');

                    if (separator > 0) {
                        meta.put(
                                line.substring(0, separator).trim(),
                                line.substring(separator + 1).trim());
                    }
                }

                content = normalized.substring(end + 5);
            }
        }

        content = stripLeadingHeading(content);

        Node document = parser.parse(content);
        String html = renderer.render(document);

        String title = meta.getOrDefault("title", slug);
        LocalDate date = parseDate(meta.get("date"));
        String summary = meta.getOrDefault("summary", "");
        List<String> tags = parseTags(meta.get("tags"));

        return new Note(
                section.key(),
                section.title(),
                slug,
                title,
                date,
                summary,
                tags,
                html
        );
    }

    private String stripLeadingHeading(String content) {
        String trimmed = content.stripLeading();

        if (!trimmed.startsWith("#")) {
            return trimmed;
        }

        int newline = trimmed.indexOf('\n');

        if (newline < 0) {
            return "";
        }

        String firstLine = trimmed.substring(0, newline).trim();

        if (firstLine.startsWith("# ")
                || firstLine.startsWith("## ")) {
            return trimmed.substring(newline + 1).stripLeading();
        }

        return trimmed;
    }

    private LocalDate parseDate(String value) {
        if (value == null || value.isBlank()) {
            return LocalDate.of(1970, 1, 1);
        }

        try {
            return LocalDate.parse(value.trim());
        } catch (DateTimeParseException e) {
            return LocalDate.of(1970, 1, 1);
        }
    }

    private List<String> parseTags(String value) {
        if (value == null || value.isBlank()) {
            return List.of();
        }

        return Arrays.stream(value.split(","))
                .map(String::trim)
                .filter(tag -> !tag.isEmpty())
                .toList();
    }
}
