package com.cloud.site;

import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ModelAttribute;

import java.time.Year;

/**
 * 给个人学习站的页面模板注入公共信息。
 */
@ControllerAdvice(assignableTypes = {
        HomeController.class,
        NoteController.class
})
public class SiteModelAdvice {

    private final SiteProfile profile;

    public SiteModelAdvice(SiteProfile profile) {
        this.profile = profile;
    }

    @ModelAttribute
    public void addSiteAttributes(Model model) {
        model.addAttribute("siteName", profile.getSiteName());
        model.addAttribute("nickname", profile.getNickname());
        model.addAttribute("email", profile.getEmail());
        model.addAttribute("github", profile.getGithub());
        model.addAttribute("tagline", profile.getTagline());
        model.addAttribute("icp", profile.getIcp());
        model.addAttribute("currentYear", Year.now().getValue());
    }
}
