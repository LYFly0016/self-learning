package com.cloud.houseprice.controller;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

/**
 * 直接访问 Demo 应用根路径时跳转到房价页面。
 * 生产环境根路径由统一 Nginx 分流到学习站。
 */
@Controller
public class DemoHomeController {

    @GetMapping({
            "/",
            "/index.html",
            "/cloud/house-price",
            "/cloud/house-price/"
    })
    public String home() {
        return "redirect:/cloud/house-price/index.html";
    }
}
