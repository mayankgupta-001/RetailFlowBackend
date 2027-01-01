package com.creator.RetailFlow.product.dto;
import java.math.BigDecimal;
import java.time.LocalDateTime;

public class ProductResponse {

    private Long id;
    private String name;
    private String barcode;
    private BigDecimal sellingPrice;
    private BigDecimal costPrice;
    private Integer stock;
    private Integer minStock;
    private String category;
    private BigDecimal taxRate;
    private BigDecimal purchaseTaxRate;
    private boolean itcEligible;
    private String hsnCode;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
    private boolean archived;
    private LocalDateTime archivedAt;
    private Long storeId;

    public ProductResponse(
            Long id,
            String name,
            String barcode,
            BigDecimal sellingPrice,
            BigDecimal costPrice,
            Integer stock,
            Integer minStock,
            String category,
            BigDecimal taxRate,
            BigDecimal purchaseTaxRate,
            boolean itcEligible,
            String hsnCode,
            LocalDateTime createdAt,
            LocalDateTime updatedAt,
            boolean archived,
            LocalDateTime archivedAt
    ) {
        this(
                id,
                name,
                barcode,
                sellingPrice,
                costPrice,
                stock,
                minStock,
                category,
                taxRate,
                purchaseTaxRate,
                itcEligible,
                hsnCode,
                createdAt,
                updatedAt,
                archived,
                archivedAt,
                null
        );
    }

    public ProductResponse(
            Long id,
            String name,
            String barcode,
            BigDecimal sellingPrice,
            BigDecimal costPrice,
            Integer stock,
            Integer minStock,
            String category,
            BigDecimal taxRate,
            BigDecimal purchaseTaxRate,
            boolean itcEligible,
            String hsnCode,
            LocalDateTime createdAt,
            LocalDateTime updatedAt,
            boolean archived,
            LocalDateTime archivedAt,
            Long storeId
    ) {
        this.id = id;
        this.name = name;
        this.barcode = barcode;
        this.sellingPrice = sellingPrice;
        this.costPrice = costPrice;
        this.stock = stock;
        this.minStock = minStock;
        this.category = category;
        this.taxRate = taxRate;
        this.purchaseTaxRate = purchaseTaxRate;
        this.itcEligible = itcEligible;
        this.hsnCode = hsnCode;
        this.createdAt = createdAt;
        this.updatedAt = updatedAt;
        this.archived = archived;
        this.archivedAt = archivedAt;
        this.storeId = storeId;
    }

    public Long getId() {
        return id;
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

    public boolean isItcEligible() {
        return itcEligible;
    }

    public String getHsnCode() {
        return hsnCode;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public LocalDateTime getUpdatedAt() {
        return updatedAt;
    }

    public boolean isArchived() {
        return archived;
    }

    public LocalDateTime getArchivedAt() {
        return archivedAt;
    }

    public Long getStoreId() {
        return storeId;
    }
}
