
package com.cloud.houseprice.controller;

import com.cloud.houseprice.entity.HousePrice;
import com.cloud.houseprice.service.HousePriceService;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/house-prices")
public class HousePriceController {

    private final HousePriceService service;

    public HousePriceController(HousePriceService service) {
        this.service = service;
    }

    @GetMapping
    public List<HousePrice> search(
            @RequestParam(required = false) String district,
            @RequestParam(required = false) String community) {

        return service.search(district, community);
    }
}
