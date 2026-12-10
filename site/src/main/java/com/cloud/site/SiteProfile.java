package com.cloud.site;

import org.springframework.stereotype.Component;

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
}
