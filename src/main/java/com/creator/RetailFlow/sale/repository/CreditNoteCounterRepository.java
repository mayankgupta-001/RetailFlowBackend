package com.creator.RetailFlow.sale.repository;

import com.creator.RetailFlow.sale.entity.CreditNoteCounter;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;

import java.util.Optional;

public interface CreditNoteCounterRepository
        extends JpaRepository<CreditNoteCounter, Long> {

    /*
     * SELECT ... FOR UPDATE on the single counter row, held until the
     * approval transaction commits. Two admins approving different
     * returns at the same time therefore cannot read the same serial.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<CreditNoteCounter> findFirstByOrderByIdAsc();
}
