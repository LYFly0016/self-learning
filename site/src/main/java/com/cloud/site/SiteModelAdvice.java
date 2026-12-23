package com.cloud.site;

import jakarta.servlet.http.HttpServletRequest;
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
    public void addSiteAttributes(Model model, HttpServletRequest request) {
        model.addAttribute("siteName", profile.getSiteName());
        model.addAttribute("nickname", profile.getNickname());
        model.addAttribute("email", profile.getEmail());
        model.addAttribute("github", profile.getGithub());
        model.addAttribute("tagline", profile.getTagline());
        model.addAttribute("icp", profile.getIcp());
        String host = resolveHost(request);
        model.addAttribute("mpsUrl", profile.getMpsUrl(host));
        model.addAttribute("mpsNumber", profile.getMpsNumber(host));
        model.addAttribute("currentYear", Year.now().getValue());
    }

    private String resolveHost(HttpServletRequest request) {
        String host = request.getHeader("Host");
        if (host == null || host.isBlank()) {
            host = request.getHeader("X-Forwarded-Host");
        }
        if (host == null || host.isBlank()) {
            host = request.getServerName();
        }
        return host;
    }
}
