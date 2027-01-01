package com.creator.RetailFlow.business.dto;

import com.creator.RetailFlow.business.entity.StoreRole;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

public class CreateStoreMembershipRequest {

    @NotBlank(message = "Username is required")
    private String username;

    @NotNull(message = "Role is required")
    private StoreRole role;

    public String getUsername() {
        return username;
    }

    public void setUsername(String username) {
        this.username = username;
    }

    public StoreRole getRole() {
        return role;
    }

    public void setRole(StoreRole role) {
        this.role = role;
    }
}
