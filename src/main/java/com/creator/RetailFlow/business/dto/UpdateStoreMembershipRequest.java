package com.creator.RetailFlow.business.dto;

import com.creator.RetailFlow.business.entity.StoreRole;
import jakarta.validation.constraints.NotNull;

public class UpdateStoreMembershipRequest {

    @NotNull(message = "Role is required")
    private StoreRole role;

    public StoreRole getRole() {
        return role;
    }

    public void setRole(StoreRole role) {
        this.role = role;
    }
}
