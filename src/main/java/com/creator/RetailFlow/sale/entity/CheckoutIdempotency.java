package com.creator.RetailFlow.sale.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OneToOne;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;

import java.time.LocalDateTime;

/*
 * One row per idempotent checkout. The key is client-supplied, so it is
 * the primary key: a second insert with the same key fails at the
 * database instead of racing a read-then-write check.
 */
@Entity
@Table(name = "checkout_idempotency")
public class CheckoutIdempotency {

    @Id
    @Column(name = "idempotency_key", length = 64, nullable = false)
    private String idempotencyKey;

    @Column(name = "request_hash", length = 64, nullable = false)
    private String requestHash;

    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "sale_id", nullable = false, unique = true)
    private Sale sale;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    protected CheckoutIdempotency() {
        // JPA
    }

    public CheckoutIdempotency(
            String idempotencyKey,
            String requestHash,
            Sale sale
    ) {
        this.idempotencyKey = idempotencyKey;
        this.requestHash = requestHash;
        this.sale = sale;
    }

    @PrePersist
    void touch() {
        if (createdAt == null) {
            createdAt = LocalDateTime.now();
        }
    }

    public String getIdempotencyKey() {
        return idempotencyKey;
    }

    public String getRequestHash() {
        return requestHash;
    }

    public Sale getSale() {
        return sale;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }
}
