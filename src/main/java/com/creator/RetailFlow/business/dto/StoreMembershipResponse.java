package com.creator.RetailFlow.business.dto;

import com.creator.RetailFlow.business.entity.StoreMembership;
import com.creator.RetailFlow.business.entity.StoreRole;

import java.time.LocalDateTime;

public class StoreMembershipResponse {

    private final Long id;
    private final Long storeId;
    private final Long userId;
    private final String username;
    private final StoreRole role;
    private final LocalDateTime createdAt;
    private final LocalDateTime updatedAt;

    public StoreMembershipResponse(
            Long id,
            Long storeId,
            Long userId,
            String username,
            StoreRole role,
            LocalDateTime createdAt,
            LocalDateTime updatedAt
    ) {
        this.id = id;
        this.storeId = storeId;
        this.userId = userId;
        this.username = username;
        this.role = role;
        this.createdAt = createdAt;
        this.updatedAt = updatedAt;
    }

    public static StoreMembershipResponse from(StoreMembership membership) {
        return new StoreMembershipResponse(
                membership.getId(),
                membership.getStore().getId(),
                membership.getUser().getId(),
                membership.getUser().getUsername(),
                membership.getRole(),
                membership.getCreatedAt(),
                membership.getUpdatedAt()
        );
    }

    public Long getId() {
        return id;
    }

    public Long getStoreId() {
        return storeId;
    }

    public Long getUserId() {
        return userId;
    }

    public String getUsername() {
        return username;
    }

    public StoreRole getRole() {
        return role;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public LocalDateTime getUpdatedAt() {
        return updatedAt;
    }
}
