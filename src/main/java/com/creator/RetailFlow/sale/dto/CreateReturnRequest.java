package com.creator.RetailFlow.sale.dto;

import com.creator.RetailFlow.sale.entity.RefundMethod;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;

public class CreateReturnRequest {

    @NotEmpty(message = "A return must contain at least one item")
    @Valid
    private List<CreateReturnItemRequest> items;

    @Size(max = 255, message = "Reason must be at most 255 characters")
    private String reason;

    @NotNull(message = "Refund method is required")
    private RefundMethod refundMethod;

    /*
     * True by default: the units go back on the shelf. Set false for
     * damaged goods that are refunded but not resold.
     */
    private Boolean restocked;

    public List<CreateReturnItemRequest> getItems() {
        return items;
    }

    public void setItems(List<CreateReturnItemRequest> items) {
        this.items = items;
    }

    public String getReason() {
        return reason;
    }

    public void setReason(String reason) {
        this.reason = reason;
    }

    public RefundMethod getRefundMethod() {
        return refundMethod;
    }

    public void setRefundMethod(RefundMethod refundMethod) {
        this.refundMethod = refundMethod;
    }

    public Boolean getRestocked() {
        return restocked;
    }

    public void setRestocked(Boolean restocked) {
        this.restocked = restocked;
    }
}
