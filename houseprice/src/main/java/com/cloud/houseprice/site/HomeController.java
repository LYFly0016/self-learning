package com.cloud.houseprice.site;

import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;

@Controller
public class HomeController {

    private final NoteService noteService;
    private final SiteSections sections;

    public HomeController(
            NoteService noteService,
            SiteSections sections) {
        this.noteService = noteService;
        this.sections = sections;
    }

    @GetMapping({"/", "/index.html"})
    public String home(Model model) {
        model.addAttribute("activeSection", "home");
        model.addAttribute("sections", sections.all());
        model.addAttribute("counts", noteService.counts());
        model.addAttribute("latestNotes", noteService.latest(4));
        model.addAttribute("totalNotes", noteService.total());

        return "index";
    }
}
