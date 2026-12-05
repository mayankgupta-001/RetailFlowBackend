package com.creator.RetailFlow.sale.dto;

import jakarta.validation.constraints.Size;

public class RejectReturnRequest {

    @Size(max = 255, message = "Reason must be at most 255 characters")
    private String reason;

    public String getReason() {
        return reason;
    }

    public void setReason(String reason) {
        this.reason = reason;
    }
}
