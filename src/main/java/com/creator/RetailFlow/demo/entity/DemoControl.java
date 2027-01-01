package com.creator.RetailFlow.demo.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.LocalDateTime;

/*
 * Single-row switch that lets the owner administrator freeze every
 * non-owner account in the public demo. It is intentionally separate
 * from the business data so a manual workspace reset cannot silently
 * re-enable editing.
 */
@Entity
@Table(name = "demo_control")
public class DemoControl {

    public static final Long SINGLETON_ID = 1L;

    @Id
    private Long id;

    @Column(name = "writes_enabled", nullable = false)
    private boolean writesEnabled = true;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    @Column(name = "updated_by", length = 100)
    private String updatedBy;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public boolean isWritesEnabled() {
        return writesEnabled;
    }

    public void setWritesEnabled(boolean writesEnabled) {
        this.writesEnabled = writesEnabled;
    }

    public LocalDateTime getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(LocalDateTime updatedAt) {
        this.updatedAt = updatedAt;
    }

    public String getUpdatedBy() {
        return updatedBy;
    }

    public void setUpdatedBy(String updatedBy) {
        this.updatedBy = updatedBy;
    }
}
