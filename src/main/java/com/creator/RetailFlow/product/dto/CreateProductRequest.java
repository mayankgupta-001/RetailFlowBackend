package com.creator.RetailFlow.product.dto;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

public class CreateProductRequest {

    @NotBlank(message = "Product name is required")
    private String name;

    // No longer required — if omitted, the backend auto-generates
    // an EAN-13 barcode.
    private String barcode;

    @NotNull(message = "Selling price is required")
    @DecimalMin(value = "0.0", inclusive = false)
    private BigDecimal sellingPrice;

    @DecimalMin(value = "0.0", inclusive = false)
    private BigDecimal costPrice;

    @NotNull(message = "Stock is required")
    @PositiveOrZero
    private Integer stock;

    @NotNull(message = "Minimum stock is required")
    @PositiveOrZero
    private Integer minStock;

    private String category;

    // Optional on create (defaults to 0%, i.e. unchanged behaviour).
    @DecimalMin(value = "0.0", message = "Tax rate cannot be negative")
    @DecimalMax(value = "100.0", message = "Tax rate cannot exceed 100")
    @Digits(
            integer = 3,
            fraction = 2,
            message = "Tax rate must have at most 2 decimal places"
    )
    private BigDecimal taxRate;

    // Optional on create (defaults to 0% purchase GST and no ITC).
    @DecimalMin(value = "0.0", message = "Purchase tax rate cannot be negative")
    @DecimalMax(value = "100.0", message = "Purchase tax rate cannot exceed 100")
    @Digits(
            integer = 3,
            fraction = 2,
            message = "Purchase tax rate must have at most 2 decimal places"
    )
    private BigDecimal purchaseTaxRate;

    private Boolean itcEligible;

    @Size(max = 8, message = "HSN code must be at most 8 characters")
    private String hsnCode;

    public CreateProductRequest() {
    }

    public String getName() {
        return name;
    }

    public String getBarcode() {
        return barcode;
    }

    public BigDecimal getSellingPrice() {
        return sellingPrice;
    }

    public BigDecimal getCostPrice() {
        return costPrice;
    }

    public Integer getStock() {
        return stock;
    }

    public Integer getMinStock() {
        return minStock;
    }

    public String getCategory() {
        return category;
    }

    public BigDecimal getTaxRate() {
        return taxRate;
    }

    public BigDecimal getPurchaseTaxRate() {
        return purchaseTaxRate;
    }

    public Boolean getItcEligible() {
        return itcEligible;
    }

    public String getHsnCode() {
        return hsnCode;
    }

    public void setName(String name) {
        this.name = name;
    }

    public void setBarcode(String barcode) {
        this.barcode = barcode;
    }

    public void setSellingPrice(BigDecimal sellingPrice) {
        this.sellingPrice = sellingPrice;
    }

    public void setCostPrice(BigDecimal costPrice) {
        this.costPrice = costPrice;
    }

    public void setStock(Integer stock) {
        this.stock = stock;
    }

    public void setMinStock(Integer minStock) {
        this.minStock = minStock;
    }

    public void setCategory(String category) {
        this.category = category;
    }

    public void setTaxRate(BigDecimal taxRate) {
        this.taxRate = taxRate;
    }

    public void setPurchaseTaxRate(BigDecimal purchaseTaxRate) {
        this.purchaseTaxRate = purchaseTaxRate;
    }

    public void setItcEligible(Boolean itcEligible) {
        this.itcEligible = itcEligible;
    }

    public void setHsnCode(String hsnCode) {
        this.hsnCode = hsnCode;
    }
}