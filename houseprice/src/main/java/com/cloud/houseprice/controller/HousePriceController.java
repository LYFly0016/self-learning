package com.cloud.houseprice.controller;

import com.cloud.houseprice.entity.HousePrice;
import com.cloud.houseprice.service.HousePriceService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;

import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * 本地数据库演示数据接口（测试版，保留）。
 * 真实国家统计局数据接口见 {@code /api/house-prices/real}。
 */
@RestController
@RequestMapping("/api/house-prices")
@Tag(name = "测试房价数据", description = "本地数据库演示数据，保留用于测试和对比")
public class HousePriceController {

    private final HousePriceService service;

    public HousePriceController(HousePriceService service) {
        this.service = service;
    }

    @GetMapping
    @Operation(
            summary = "查询测试房价（本地演示数据）",
            description = "根据行政区和小区名称查询本地数据库中的演示数据；"
                    + "真实数据请使用 /api/house-prices/real"
    )
    @SecurityRequirement(name = "SessionCookie")
    public List<HousePrice> search(
            @RequestParam(required = false) String district,
            @RequestParam(required = false) String community) {

        return service.search(district, community);
    }
}