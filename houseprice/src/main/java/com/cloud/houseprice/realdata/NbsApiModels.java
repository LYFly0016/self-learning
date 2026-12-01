package com.cloud.houseprice.realdata;

import java.util.List;

/**
 * 国家统计局数据接口的请求 / 响应结构。
 * 字段名与接口 JSON 保持一致，避免额外的序列化配置。
 */
public final class NbsApiModels {

    private NbsApiModels() {
    }

    public record EsDataQuery(
            String cid,
            List<String> indicatorIds,
            String daCatalogId,
            List<Area> das,
            String showType,
            List<String> dts,
            String rootId) {
    }

    public record Area(String text, String value) {
    }

    public record EsDataResponse(
            List<CityData> data,
            Boolean success,
            Integer state,
            String message) {
    }

    public record CityData(
            String code,
            String name,
            List<Value> values) {
    }

    public record Value(
            String _id,
            String _name,
            String value,
            String dt,
            String dt_name) {
    }

    public record CityListResponse(List<CityName> data) {
    }

    public record CityName(
            String name_value,
            String name_text,
            String show_name) {
    }
}
