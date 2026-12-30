package com.creator.RetailFlow.business.repository;

import com.creator.RetailFlow.business.entity.Store;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface StoreRepository extends JpaRepository<Store, Long> {

    List<Store> findByBusiness_IdOrderByNameAsc(Long businessId);

    List<Store> findByBusiness_IdAndActiveTrueOrderByNameAsc(Long businessId);

    Optional<Store> findByBusiness_IdAndCode(Long businessId, String code);

    Optional<Store> findByIdAndBusiness_Id(Long id, Long businessId);

    Optional<Store> findFirstByBusiness_IdOrderByIdAsc(Long businessId);

    boolean existsByBusiness_IdAndCode(Long businessId, String code);

    boolean existsByBusiness_IdAndCodeAndIdNot(
            Long businessId,
            String code,
            Long id
    );
}
