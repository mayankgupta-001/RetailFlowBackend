package com.creator.RetailFlow.sale.dto;

import com.creator.RetailFlow.sale.entity.DiscountType;
import com.creator.RetailFlow.sale.entity.PaymentMethod;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;
import java.util.List;

public class CheckoutRequest {

    @NotEmpty(message = "Cart cannot be empty")
    @Valid
    private List<CheckoutItemRequest> items;

    @NotNull(message = "Discount is required")
    @DecimalMin(
            value = "0.00",
            message = "Discount cannot be negative"
    )
    @Digits(
            integer = 10,
            fraction = 2,
            message = "Discount must have at most 2 decimal places"
    )
    private BigDecimal discount = BigDecimal.ZERO;

    @NotNull(message = "Discount type is required")
    private DiscountType discountType = DiscountType.FIXED;

    /*
     * Optional reference to a scheduled discount (issue #15). When set,
     * the backend resolves and applies the discount itself; the client
     * can never dictate the value or bypass the schedule. Mutually
     * exclusive with a manual discount > 0.
     */
    private Long discountId;

    /*
     * Legacy single-payment field: kept for backward compatibility with
     * existing clients. When payments is omitted, the backend records a
     * single payment for this method equal to the final sale total.
     */
    private PaymentMethod paymentMethod;

    /*
     * Split payments (issue #39). When present, this is authoritative:
     * every entry must have a supported method and a positive amount,
     * and the amounts must sum exactly to the final sale total.
     */
    @Valid
    private List<CheckoutPaymentRequest> payments;

    public List<CheckoutItemRequest> getItems() {
        return items;
    }

    public void setItems(List<CheckoutItemRequest> items) {
        this.items = items;
    }

    public BigDecimal getDiscount() {
        return discount;
    }

    public void setDiscount(BigDecimal discount) {
        this.discount = discount;
    }

    public DiscountType getDiscountType() {
        return discountType;
    }

    public void setDiscountType(DiscountType discountType) {
        this.discountType = discountType;
    }

    public Long getDiscountId() {
        return discountId;
    }

    public void setDiscountId(Long discountId) {
        this.discountId = discountId;
    }

    public PaymentMethod getPaymentMethod() {
        return paymentMethod;
    }

    public void setPaymentMethod(PaymentMethod paymentMethod) {
        this.paymentMethod = paymentMethod;
    }

    public List<CheckoutPaymentRequest> getPayments() {
        return payments;
    }

    public void setPayments(List<CheckoutPaymentRequest> payments) {
        this.payments = payments;
    }
}