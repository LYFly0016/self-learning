package com.cloud.houseprice.realdata;

import java.util.List;

/**
 * 真实房价指数响应。
 */
public record RealHousePriceResponse(
        String source,
        String month,
        String monthCode,
        String fetchedAt,
        List<CityHousePriceIndex> cities) {
}
