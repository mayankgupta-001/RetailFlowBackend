package com.creator.RetailFlow.sale.dto;

import com.creator.RetailFlow.sale.entity.PaymentMethod;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

public class SaleResponse {

    private Long id;
    private String invoiceNumber;
    private Long storeId;
    private String storeName;
    private String storeCode;
    private BigDecimal subtotal;
    private BigDecimal discount;
    private BigDecimal total;
    private BigDecimal taxableAmount;
    private BigDecimal taxAmount;
    private BigDecimal cgstAmount;
    private BigDecimal sgstAmount;
    private BigDecimal returnedTotal;
    private BigDecimal pendingReturnTotal;
    private BigDecimal refundedTaxableAmount;
    private BigDecimal refundedTaxAmount;
    private BigDecimal refundedCgstAmount;
    private BigDecimal refundedSgstAmount;
    private PaymentMethod paymentMethod;
    private List<SalePaymentResponse> payments;
    private String soldBy;
    private LocalDateTime createdAt;
    private List<SaleItemResponse> items;
    private boolean voided;
    public boolean isVoided() {
        return voided;
    }

    public void setVoided(boolean voided) {
        this.voided = voided;
    }

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getInvoiceNumber() {
        return invoiceNumber;
    }

    public void setInvoiceNumber(String invoiceNumber) {
        this.invoiceNumber = invoiceNumber;
    }

    public Long getStoreId() {
        return storeId;
    }

    public void setStoreId(Long storeId) {
        this.storeId = storeId;
    }

    public String getStoreName() {
        return storeName;
    }

    public void setStoreName(String storeName) {
        this.storeName = storeName;
    }

    public String getStoreCode() {
        return storeCode;
    }

    public void setStoreCode(String storeCode) {
        this.storeCode = storeCode;
    }

    public BigDecimal getSubtotal() {
        return subtotal;
    }

    public void setSubtotal(BigDecimal subtotal) {
        this.subtotal = subtotal;
    }

    public BigDecimal getDiscount() {
        return discount;
    }

    public void setDiscount(BigDecimal discount) {
        this.discount = discount;
    }

    public BigDecimal getTotal() {
        return total;
    }

    public void setTotal(BigDecimal total) {
        this.total = total;
    }

    public BigDecimal getTaxableAmount() {
        return taxableAmount;
    }

    public void setTaxableAmount(BigDecimal taxableAmount) {
        this.taxableAmount = taxableAmount;
    }

    public BigDecimal getTaxAmount() {
        return taxAmount;
    }

    public void setTaxAmount(BigDecimal taxAmount) {
        this.taxAmount = taxAmount;
    }

    public BigDecimal getCgstAmount() {
        return cgstAmount;
    }

    public void setCgstAmount(BigDecimal cgstAmount) {
        this.cgstAmount = cgstAmount;
    }

    public BigDecimal getSgstAmount() {
        return sgstAmount;
    }

    public void setSgstAmount(BigDecimal sgstAmount) {
        this.sgstAmount = sgstAmount;
    }

    public BigDecimal getReturnedTotal() {
        return returnedTotal;
    }

    public void setReturnedTotal(BigDecimal returnedTotal) {
        this.returnedTotal = returnedTotal;
    }

    public BigDecimal getPendingReturnTotal() {
        return pendingReturnTotal;
    }

    public void setPendingReturnTotal(BigDecimal pendingReturnTotal) {
        this.pendingReturnTotal = pendingReturnTotal;
    }

    public BigDecimal getRefundedTaxableAmount() {
        return refundedTaxableAmount;
    }

    public void setRefundedTaxableAmount(BigDecimal refundedTaxableAmount) {
        this.refundedTaxableAmount = refundedTaxableAmount;
    }

    public BigDecimal getRefundedTaxAmount() {
        return refundedTaxAmount;
    }

    public void setRefundedTaxAmount(BigDecimal refundedTaxAmount) {
        this.refundedTaxAmount = refundedTaxAmount;
    }

    public BigDecimal getRefundedCgstAmount() {
        return refundedCgstAmount;
    }

    public void setRefundedCgstAmount(BigDecimal refundedCgstAmount) {
        this.refundedCgstAmount = refundedCgstAmount;
    }

    public BigDecimal getRefundedSgstAmount() {
        return refundedSgstAmount;
    }

    public void setRefundedSgstAmount(BigDecimal refundedSgstAmount) {
        this.refundedSgstAmount = refundedSgstAmount;
    }

    public PaymentMethod getPaymentMethod() {
        return paymentMethod;
    }

    public void setPaymentMethod(PaymentMethod paymentMethod) {
        this.paymentMethod = paymentMethod;
    }

    public List<SalePaymentResponse> getPayments() {
        return payments;
    }

    public void setPayments(List<SalePaymentResponse> payments) {
        this.payments = payments;
    }

    public String getSoldBy() {
        return soldBy;
    }

    public void setSoldBy(String soldBy) {
        this.soldBy = soldBy;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(LocalDateTime createdAt) {
        this.createdAt = createdAt;
    }

    public List<SaleItemResponse> getItems() {
        return items;
    }

    public void setItems(List<SaleItemResponse> items) {
        this.items = items;
    }
}
