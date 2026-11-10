
package com.cloud.houseprice.repository;

import com.cloud.houseprice.entity.HousePrice;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface HousePriceRepository
        extends JpaRepository<HousePrice, Long> {

    List<HousePrice> findByDistrict(String district);

    List<HousePrice> findByDistrictAndCommunityContaining(
            String district, String community);
}
