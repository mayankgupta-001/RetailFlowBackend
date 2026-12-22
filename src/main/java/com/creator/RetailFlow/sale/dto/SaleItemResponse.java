package com.creator.RetailFlow.sale.dto;

import java.math.BigDecimal;

public class SaleItemResponse {

    private Long id;
    private Long productId;
    private String productName;
    private String barcode;
    private BigDecimal price;
    // Only populated on ADMIN report responses; null for cashier-facing
    // invoice reads so cost never leaks to the shop floor.
    private BigDecimal costPrice;
    // Purchase-side GST snapshot, same ADMIN-only exposure as costPrice.
    private BigDecimal purchaseTaxRate;
    private Boolean itcEligible;
    private Integer quantity;
    private BigDecimal subtotal;
    private BigDecimal taxRate;
    private String hsnCode;
    private BigDecimal taxableAmount;
    private BigDecimal taxAmount;
    private BigDecimal cgstAmount;
    private BigDecimal sgstAmount;
    private int returnedQuantity;
    private int pendingReturnQuantity;
    private BigDecimal refundedAmount;
    private BigDecimal refundedTaxableAmount;
    private BigDecimal refundedTaxAmount;
    private BigDecimal refundedCgstAmount;
    private BigDecimal refundedSgstAmount;
    private int restockedQuantity;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Long getProductId() {
        return productId;
    }

    public void setProductId(Long productId) {
        this.productId = productId;
    }

    public String getProductName() {
        return productName;
    }

    public void setProductName(String productName) {
        this.productName = productName;
    }

    public String getBarcode() {
        return barcode;
    }

    public void setBarcode(String barcode) {
        this.barcode = barcode;
    }

    public BigDecimal getPrice() {
        return price;
    }

    public void setPrice(BigDecimal price) {
        this.price = price;
    }

    public BigDecimal getCostPrice() {
        return costPrice;
    }

    public void setCostPrice(BigDecimal costPrice) {
        this.costPrice = costPrice;
    }

    public BigDecimal getPurchaseTaxRate() {
        return purchaseTaxRate;
    }

    public void setPurchaseTaxRate(BigDecimal purchaseTaxRate) {
        this.purchaseTaxRate = purchaseTaxRate;
    }

    public Boolean getItcEligible() {
        return itcEligible;
    }

    public void setItcEligible(Boolean itcEligible) {
        this.itcEligible = itcEligible;
    }

    public Integer getQuantity() {
        return quantity;
    }

    public void setQuantity(Integer quantity) {
        this.quantity = quantity;
    }

    public BigDecimal getSubtotal() {
        return subtotal;
    }

    public void setSubtotal(BigDecimal subtotal) {
        this.subtotal = subtotal;
    }

    public BigDecimal getTaxRate() {
        return taxRate;
    }

    public void setTaxRate(BigDecimal taxRate) {
        this.taxRate = taxRate;
    }

    public String getHsnCode() {
        return hsnCode;
    }

    public void setHsnCode(String hsnCode) {
        this.hsnCode = hsnCode;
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

    public int getReturnedQuantity() {
        return returnedQuantity;
    }

    public void setReturnedQuantity(int returnedQuantity) {
        this.returnedQuantity = returnedQuantity;
    }

    public int getPendingReturnQuantity() {
        return pendingReturnQuantity;
    }

    public void setPendingReturnQuantity(int pendingReturnQuantity) {
        this.pendingReturnQuantity = pendingReturnQuantity;
    }

    public BigDecimal getRefundedAmount() {
        return refundedAmount;
    }

    public void setRefundedAmount(BigDecimal refundedAmount) {
        this.refundedAmount = refundedAmount;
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

    public int getRestockedQuantity() {
        return restockedQuantity;
    }

    public void setRestockedQuantity(int restockedQuantity) {
        this.restockedQuantity = restockedQuantity;
    }
}