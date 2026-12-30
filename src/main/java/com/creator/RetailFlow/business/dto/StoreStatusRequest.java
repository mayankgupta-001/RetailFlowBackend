package com.creator.RetailFlow.business.dto;

import jakarta.validation.constraints.NotNull;

public class StoreStatusRequest {

    @NotNull(message = "Active status is required")
    private Boolean active;

    public Boolean getActive() {
        return active;
    }

    public void setActive(Boolean active) {
        this.active = active;
    }
}
