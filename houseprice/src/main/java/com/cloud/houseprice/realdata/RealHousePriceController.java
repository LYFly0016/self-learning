package com.cloud.houseprice.realdata;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 真实房价指数查询。
 * 数据来源：国家统计局 70 个大中城市商品住宅销售价格变动情况。
 */
@RestController
@RequestMapping("/api/house-prices/real")
@Tag(
        name = "真实房价指数",
        description = "国家统计局 70 个大中城市住宅销售价格指数"
)
public class RealHousePriceController {

    private final NbsHousePriceService service;

    public RealHousePriceController(NbsHousePriceService service) {
        this.service = service;
    }

    @GetMapping
    @Operation(
            summary = "查询 70 城住宅销售价格指数",
            description = "返回国家统计局最新月份的新建商品住宅、二手住宅价格指数；"
                    + "指数以 100 为基准，高于 100 为上涨，低于 100 为下跌。"
                    + "数据缓存 6 小时。"
    )
    @SecurityRequirement(name = "SessionCookie")
    public RealHousePriceResponse latest(
            @RequestParam(required = false) String city) {

        return service.getLatest(city);
    }
}
