package com.cloud.houseprice.realdata;

import com.cloud.houseprice.common.BusinessException;
import com.cloud.houseprice.common.ErrorCode;
import com.cloud.houseprice.realdata.NbsApiModels.CityData;
import com.cloud.houseprice.realdata.NbsApiModels.CityListResponse;
import com.cloud.houseprice.realdata.NbsApiModels.CityName;
import com.cloud.houseprice.realdata.NbsApiModels.EsDataResponse;
import com.cloud.houseprice.realdata.NbsApiModels.Value;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.text.Collator;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 国家统计局 70 城房价指数服务。
 * 数据每月更新一次，这里做内存缓存，避免每次页面请求都访问统计局站点。
 */
@Service
public class NbsHousePriceService {

    private static final Logger log =
            LoggerFactory.getLogger(NbsHousePriceService.class);

    private static final DateTimeFormatter FETCHED_AT_FORMAT =
            DateTimeFormatter.ISO_OFFSET_DATE_TIME;

    private final NbsHousePriceClient client;
    private final NbsProperties properties;

    private volatile Snapshot snapshot;

    public NbsHousePriceService(
            NbsHousePriceClient client,
            NbsProperties properties) {
        this.client = client;
        this.properties = properties;
    }

    /**
     * 获取最新月份 70 城房价指数，可按城市名称或城市编码过滤。
     */
    public RealHousePriceResponse getLatest(String city) {
        RealHousePriceResponse response = getLatestCached();

        if (city == null || city.isBlank()) {
            return response;
        }

        String keyword = city.trim();

        List<CityHousePriceIndex> filtered = response.cities()
                .stream()
                .filter(item -> item.cityName().contains(keyword)
                        || item.cityCode().equals(keyword))
                .toList();

        return new RealHousePriceResponse(
                response.source(),
                response.month(),
                response.monthCode(),
                response.fetchedAt(),
                filtered
        );
    }

    private RealHousePriceResponse getLatestCached() {
        Snapshot current = snapshot;

        if (current != null && !isExpired(current)) {
            return current.response();
        }

        synchronized (this) {
            current = snapshot;

            if (current != null && !isExpired(current)) {
                return current.response();
            }

            try {
                RealHousePriceResponse fresh = fetch();
                snapshot = new Snapshot(fresh, Instant.now());
                return fresh;

            } catch (RuntimeException e) {
                if (current != null) {
                    log.warn("刷新国家统计局数据失败，返回 {} 的缓存数据",
                            current.fetchedAt(), e);
                    return current.response();
                }

                if (e instanceof BusinessException be) {
                    throw be;
                }

                throw new BusinessException(
                        ErrorCode.UPSTREAM_ERROR,
                        "房价数据暂时不可用，请稍后重试");
            }
        }
    }

    private boolean isExpired(Snapshot snapshot) {
        int cacheMinutes = Math.max(1, properties.getCacheMinutes());

        return Duration.between(snapshot.fetchedAt(), Instant.now())
                .toMinutes() >= cacheMinutes;
    }

    private RealHousePriceResponse fetch() {
        EsDataResponse dataResponse = client.fetchLatest();
        Map<String, String> cityNames = fetchCityNames();

        String monthCode = null;
        String monthName = null;
        List<CityHousePriceIndex> cities = new ArrayList<>();

        for (CityData city : dataResponse.data()) {
            Map<String, String> values = new HashMap<>();

            if (city.values() != null) {
                for (Value value : city.values()) {
                    if (value._id() != null) {
                        values.put(value._id(), value.value());
                    }

                    if (monthCode == null
                            && value.dt() != null
                            && value.value() != null
                            && !value.value().isBlank()) {
                        monthCode = value.dt();
                        monthName = value.dt_name();
                    }
                }
            }

            String cityName = cityNames.get(city.code());

            if (cityName == null) {
                cityName = city.name() != null
                        ? city.name()
                        : city.code();
            }

            cities.add(new CityHousePriceIndex(
                    city.code(),
                    cityName,
                    parseIndex(values.get(
                            properties.getNewHomeMomId())),
                    parseIndex(values.get(
                            properties.getNewHomeYoyId())),
                    parseIndex(values.get(
                            properties.getSecondHandMomId())),
                    parseIndex(values.get(
                            properties.getSecondHandYoyId()))
            ));
        }

        if (monthCode == null) {
            throw new BusinessException(
                    ErrorCode.UPSTREAM_ERROR,
                    "国家统计局未返回有效月份数据");
        }

        Collator collator = Collator.getInstance(Locale.CHINA);
        cities.sort((left, right) ->
                collator.compare(left.cityName(), right.cityName()));

        log.info("获取国家统计局房价指数成功: month={}, cities={}",
                monthCode, cities.size());

        return new RealHousePriceResponse(
                "国家统计局",
                monthName != null ? monthName : monthCode,
                monthCode,
                OffsetDateTime.now().format(FETCHED_AT_FORMAT),
                List.copyOf(cities)
        );
    }

    /**
     * 城市名称只用于展示，失败时降级为接口返回的英文名称。
     */
    private Map<String, String> fetchCityNames() {
        try {
            CityListResponse response = client.fetchCityList();

            return response.data()
                    .stream()
                    .filter(item -> item.name_value() != null
                            && item.name_text() != null)
                    .collect(Collectors.toMap(
                            CityName::name_value,
                            CityName::name_text,
                            (left, right) -> left));

        } catch (RuntimeException e) {
            log.warn("获取国家统计局城市中文名称失败，使用英文名称降级", e);
            return Map.of();
        }
    }

    private BigDecimal parseIndex(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }

        try {
            return new BigDecimal(value.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private record Snapshot(
            RealHousePriceResponse response,
            Instant fetchedAt) {
    }
}
