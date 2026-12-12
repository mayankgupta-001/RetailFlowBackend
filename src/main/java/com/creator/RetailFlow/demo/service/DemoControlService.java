package com.creator.RetailFlow.demo.service;

import com.creator.RetailFlow.demo.entity.DemoControl;
import com.creator.RetailFlow.demo.repository.DemoControlRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

/*
 * Reads and flips the owner's demo write switch.
 *
 * The value is read from the database on every check rather than cached:
 * that keeps the kill switch correct if the row is changed by another
 * instance or by hand, and a one-row lookup on a mutating request costs
 * nothing compared with the write the request is about to perform.
 */
@Service
public class DemoControlService {

    private final DemoControlRepository repository;

    public DemoControlService(DemoControlRepository repository) {
        this.repository = repository;
    }

    @Transactional
    public boolean isWritesEnabled() {
        return getOrCreate().isWritesEnabled();
    }

    @Transactional
    public DemoControl setWritesEnabled(
            boolean enabled,
            String updatedBy
    ) {
        DemoControl control = getOrCreate();
        control.setWritesEnabled(enabled);
        control.setUpdatedAt(LocalDateTime.now());
        control.setUpdatedBy(updatedBy);
        return repository.save(control);
    }

    @Transactional
    public DemoControl getOrCreate() {
        return repository.findById(DemoControl.SINGLETON_ID)
                .orElseGet(() -> {
                    DemoControl control = new DemoControl();
                    control.setId(DemoControl.SINGLETON_ID);
                    control.setWritesEnabled(true);
                    control.setUpdatedAt(LocalDateTime.now());
                    control.setUpdatedBy("system");
                    return repository.save(control);
                });
    }
}
