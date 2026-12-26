package com.creator.RetailFlow.sale.dto;

import com.creator.RetailFlow.sale.entity.PaymentMethod;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;

public class CheckoutPaymentRequest {

    @NotNull(message = "Payment method is required")
    private PaymentMethod method;

    @NotNull(message = "Payment amount is required")
    @DecimalMin(
            value = "0.01",
            message = "Payment amount must be greater than 0"
    )
    @Digits(
            integer = 10,
            fraction = 2,
            message = "Payment amount must have at most 2 decimal places"
    )
    private BigDecimal amount;

    public CheckoutPaymentRequest() {
    }

    public CheckoutPaymentRequest(PaymentMethod method, BigDecimal amount) {
        this.method = method;
        this.amount = amount;
    }

    public PaymentMethod getMethod() {
        return method;
    }

    public void setMethod(PaymentMethod method) {
        this.method = method;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public void setAmount(BigDecimal amount) {
        this.amount = amount;
    }
}
