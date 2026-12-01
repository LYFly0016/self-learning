package com.cloud.houseprice.realdata;

import lombok.Data;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 国家统计局公开数据接口配置。
 * 接口无官方文档，参数变化时可通过 application.properties 或环境变量调整。
 */
@Data
@Component
@ConfigurationProperties(prefix = "houseprice.nbs")
public class NbsProperties {

    private String baseUrl;

    private String pageReferer;

    private String datasetId;

    private String rootId;

    private String cityCatalogId;

    private String newHomeMomId;

    private String newHomeYoyId;

    private String secondHandMomId;

    private String secondHandYoyId;

    private int cacheMinutes = 360;

    private int connectTimeoutSeconds = 5;

    private int readTimeoutSeconds = 20;
}
