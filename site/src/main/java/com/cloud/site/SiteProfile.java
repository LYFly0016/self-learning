package com.cloud.site;

import org.springframework.stereotype.Component;

import java.util.Locale;

/**
 * 个人学习站的展示信息。
 * 修改这里即可同步更新页面中的站点名称、昵称和联系方式。
 */
@Component
public class SiteProfile {

    public String getSiteName() {
        return "Cloudfly学习总结";
    }

    public String getNickname() {
        return "Cloud";
    }

    public String getEmail() {
        return "370678071@qq.com";
    }

    public String getGithub() {
        return "https://github.com/LYFly0016/self-learning";
    }

    public String getTagline() {
        return "本人学习博客总结";
    }

    public String getIcp() {
        return "粤ICP备2026200568号";
    }

    /**
     * 公安联网备案号按访问域名区分：.cn 与 .com 各一条。
     */
    public String getMpsCode(String host) {
        return isComHost(host) ? "44030002021684" : "44030002021683";
    }

    public String getMpsNumber(String host) {
        return "粤公网安备" + getMpsCode(host) + "号";
    }

    public String getMpsUrl(String host) {
        return "https://beian.mps.gov.cn/#/query/webSearch?code=" + getMpsCode(host);
    }

    private boolean isComHost(String host) {
        if (host == null) {
            return false;
        }
        String normalized = host.trim().toLowerCase(Locale.ROOT);
        int colon = normalized.indexOf(':');
        if (colon >= 0) {
            normalized = normalized.substring(0, colon);
        }
        return normalized.equals("cloudfly-dev.com") || normalized.endsWith(".cloudfly-dev.com");
    }
}
