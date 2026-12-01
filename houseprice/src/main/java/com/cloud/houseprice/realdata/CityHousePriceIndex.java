package com.cloud.houseprice.realdata;

import java.math.BigDecimal;

/**
 * 单个城市的住宅销售价格指数。
 * 指数为 100 表示持平，高于 100 表示上涨，低于 100 表示下跌。
 */
public record CityHousePriceIndex(
        String cityCode,
        String cityName,
        BigDecimal newHomeMom,
        BigDecimal newHomeYoy,
        BigDecimal secondHandMom,
        BigDecimal secondHandYoy) {
}
