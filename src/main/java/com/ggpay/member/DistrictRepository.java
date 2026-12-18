package com.ggpay.member;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface DistrictRepository extends JpaRepository<District, Long> {

    Optional<District> findByStateAndNameIgnoreCase(String state, String name);

    /** The last code given out in a state, such as GJ007, or null. */
    @Query("select max(d.code) from District d where d.state = :state")
    String lastCode(String state);
}
