package com.creator.RetailFlow.business.repository;

import com.creator.RetailFlow.business.entity.Business;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface BusinessRepository extends JpaRepository<Business, Long> {

    List<Business> findByOwner_IdOrderByNameAsc(Long ownerId);

    Optional<Business> findFirstByOwner_IdOrderByIdAsc(Long ownerId);

    Optional<Business> findFirstByOrderByIdAsc();
}
