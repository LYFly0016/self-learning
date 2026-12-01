package com.cloud.houseprice.site;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

/**
 * 旧版云端 Demo 页面已经移动到 /cloud/house-price/ 下，
 * 这里保留旧地址跳转，避免原有书签失效。
 */
@Controller
public class LegacyRedirectController {

    @GetMapping("/house-price.html")
    public String housePrice() {
        return "redirect:/cloud/house-price/house-price.html";
    }

    @GetMapping("/real-house-price.html")
    public String realHousePrice() {
        return "redirect:/cloud/house-price/real-house-price.html";
    }

    @GetMapping("/login.html")
    public String login() {
        return "redirect:/cloud/house-price/login.html";
    }

    @GetMapping("/register.html")
    public String register() {
        return "redirect:/cloud/house-price/register.html";
    }
}
