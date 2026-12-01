package com.cloud.houseprice.realdata;

import com.cloud.houseprice.common.BusinessException;
import com.cloud.houseprice.common.ErrorCode;
import com.cloud.houseprice.realdata.NbsApiModels.CityData;
import com.cloud.houseprice.realdata.NbsApiModels.CityListResponse;
import com.cloud.houseprice.realdata.NbsApiModels.EsDataQuery;
import com.cloud.houseprice.realdata.NbsApiModels.EsDataResponse;
import com.cloud.houseprice.realdata.NbsApiModels.Value;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.time.Duration;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.List;

/**
 * 国家统计局公开数据接口客户端。
 *
 * <p>接口地址：https://data.stats.gov.cn/dg/website/publicrelease/web/external
 * 该接口无官方文档，属于站点内部 AJAX 接口，可能随站点改版变化。</p>
 */
@Component
public class NbsHousePriceClient {

    private static final Logger log =
            LoggerFactory.getLogger(NbsHousePriceClient.class);

    private static final String API_PREFIX =
            "/dg/website/publicrelease/web/external";

    private static final DateTimeFormatter MONTH_FORMAT =
            DateTimeFormatter.ofPattern("yyyyMM");

    private static final String USER_AGENT =
            "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 "
                    + "(KHTML, like Gecko) Chrome/120.0 Safari/537.36";

    private final NbsProperties properties;
    private final RestClient restClient;

    public NbsHousePriceClient(NbsProperties properties) {
        this.properties = properties;

        SimpleClientHttpRequestFactory requestFactory =
                new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(
                Duration.ofSeconds(properties.getConnectTimeoutSeconds()));
        requestFactory.setReadTimeout(
                Duration.ofSeconds(properties.getReadTimeoutSeconds()));

        this.restClient = RestClient.builder()
                .baseUrl(properties.getBaseUrl())
                .requestFactory(requestFactory)
                .defaultHeader(HttpHeaders.USER_AGENT, USER_AGENT)
                .defaultHeader(HttpHeaders.REFERER,
                        properties.getPageReferer())
                .defaultHeader(HttpHeaders.ACCEPT_LANGUAGE,
                        "zh-CN,zh;q=0.9")
                .build();
    }

    /**
     * 查询 70 城最新月份的住宅销售价格指数。
     * showType=2 返回所选时间范围内末尾月份的城市截面数据；
     * 统计局通常月中才发布上月数据，因此从上一个自然月向前最多回溯 3 个月，
     * 直到取到有值的最新月份。
     */
    public EsDataResponse fetchLatest() {
        for (int monthsBack = 1; monthsBack <= 3; monthsBack++) {
            YearMonth end = YearMonth.now().minusMonths(monthsBack);
            YearMonth start = end.minusMonths(11);

            String dateRange = start.format(MONTH_FORMAT) + "MM-"
                    + end.format(MONTH_FORMAT) + "MM";

            EsDataQuery query = new EsDataQuery(
                    properties.getDatasetId(),
                    List.of(
                            properties.getNewHomeMomId(),
                            properties.getNewHomeYoyId(),
                            properties.getSecondHandMomId(),
                            properties.getSecondHandYoyId()
                    ),
                    properties.getCityCatalogId(),
                    List.of(),
                    "2",
                    List.of(dateRange),
                    properties.getRootId()
            );

            EsDataResponse response = requestEsData(query);

            if (hasData(response)) {
                if (monthsBack > 1) {
                    log.info("国家统计局最新月份暂未发布，使用 {} 的数据",
                            end);
                }
                return response;
            }

            log.info("国家统计局 {} 月暂无数据，尝试上一个月", end);
        }

        throw new BusinessException(
                ErrorCode.UPSTREAM_ERROR,
                "国家统计局近 3 个月均未返回有效房价数据");
    }

    private EsDataResponse requestEsData(EsDataQuery query) {
        try {
            EsDataResponse response = restClient.post()
                    .uri(API_PREFIX + "/stream/esData")
                    .contentType(MediaType.APPLICATION_JSON)
                    .accept(MediaType.APPLICATION_JSON)
                    .body(query)
                    .retrieve()
                    .body(EsDataResponse.class);

            if (response == null
                    || !Boolean.TRUE.equals(response.success())
                    || response.data() == null
                    || response.data().isEmpty()) {

                throw new BusinessException(
                        ErrorCode.UPSTREAM_ERROR,
                        "国家统计局返回了空数据");
            }

            return response;

        } catch (BusinessException e) {
            throw e;

        } catch (RuntimeException e) {
            log.warn("调用国家统计局房价指数接口失败", e);

            throw new BusinessException(
                    ErrorCode.UPSTREAM_ERROR,
                    "国家统计局数据接口暂时不可用");
        }
    }

    private boolean hasData(EsDataResponse response) {
        if (response == null || response.data() == null) {
            return false;
        }

        for (CityData city : response.data()) {
            if (city.values() == null) {
                continue;
            }

            for (Value value : city.values()) {
                if (value.value() != null
                        && !value.value().isBlank()) {
                    return true;
                }
            }
        }

        return false;
    }

    /**
     * 查询 70 城城市编码与中文名称映射。
     */
    public CityListResponse fetchCityList() {
        try {
            CityListResponse response = restClient.get()
                    .uri(uriBuilder -> uriBuilder
                            .path(API_PREFIX + "/getDasByDaCatalogId")
                            .queryParam("daCid",
                                    properties.getCityCatalogId())
                            .build())
                    .accept(MediaType.APPLICATION_JSON)
                    .retrieve()
                    .body(CityListResponse.class);

            if (response == null || response.data() == null) {
                throw new BusinessException(
                        ErrorCode.UPSTREAM_ERROR,
                        "国家统计局返回了空的城市列表");
            }

            return response;

        } catch (BusinessException e) {
            throw e;

        } catch (RuntimeException e) {
            log.warn("调用国家统计局城市列表接口失败", e);

            throw new BusinessException(
                    ErrorCode.UPSTREAM_ERROR,
                    "国家统计局城市列表接口暂时不可用");
        }
    }
}
