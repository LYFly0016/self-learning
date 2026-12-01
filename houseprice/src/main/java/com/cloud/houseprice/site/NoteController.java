package com.cloud.houseprice.site;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.server.ResponseStatusException;

@Controller
@RequestMapping("/notes")
public class NoteController {

    private final NoteService noteService;
    private final SiteSections sections;

    public NoteController(
            NoteService noteService,
            SiteSections sections) {
        this.noteService = noteService;
        this.sections = sections;
    }

    @GetMapping("/{section}")
    public String section(
            @PathVariable String section,
            Model model) {

        SiteSection siteSection = sections.find(section)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND));

        model.addAttribute("activeSection", section);
        model.addAttribute("section", siteSection);
        model.addAttribute("notes",
                noteService.bySection(section));

        return "notes/section";
    }

    @GetMapping("/{section}/{slug}")
    public String article(
            @PathVariable String section,
            @PathVariable String slug,
            Model model) {

        SiteSection siteSection = sections.find(section)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND));

        Note note = noteService.find(section, slug)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND));

        model.addAttribute("activeSection", section);
        model.addAttribute("section", siteSection);
        model.addAttribute("note", note);

        return "notes/article";
    }
}
