
package com.cloud.houseprice.service;

import com.cloud.houseprice.entity.HousePrice;
import com.cloud.houseprice.repository.HousePriceRepository;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
public class HousePriceService {

    private final HousePriceRepository repository;

    public HousePriceService(HousePriceRepository repository) {
        this.repository = repository;
    }

    public List<HousePrice> search(String district, String community) {
        String selectedDistrict =
                (district == null || district.isBlank())
                        ? "巴南区"
                        : district.trim();

        if (community == null || community.isBlank()) {
            return repository.findByDistrict(selectedDistrict);
        }

        return repository.findByDistrictAndCommunityContaining(
                selectedDistrict, community.trim());
    }
}
