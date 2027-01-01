package com.creator.RetailFlow.product.entity;

import com.creator.RetailFlow.business.entity.Business;
import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.LocalDateTime;

@Entity
@Table(
        name = "products",
        indexes = @Index(
                name = "idx_products_business_id",
                columnList = "business_id"
        )
)
public class Product {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "business_id", nullable = false)
    private Business business;

    @Column(nullable = false)
    private String name;

    @Column(nullable = false, unique = true)
    private String barcode;

    @Column(name = "selling_price", nullable = false, precision = 12, scale = 2)
    private BigDecimal sellingPrice;

    @Column(name = "cost_price", precision = 12, scale = 2)
    private BigDecimal costPrice;

    // Stock is stored per store in store_inventory (issue #61). This
    // transient field only preserves lightweight unit-test/mock fixtures and
    // is never persisted; production reads always come from store_inventory.
    @Transient
    private Integer stock;

    @Column(name = "min_stock", nullable = false)
    private Integer minStock;

    private String category;

    // GST rate applied to sellingPrice, which is tax-inclusive (issue #21).
    @Column(name = "tax_rate", nullable = false, precision = 5, scale = 2)
    private BigDecimal taxRate = BigDecimal.ZERO;

    // GST rate baked into costPrice, which is tax-inclusive too. It can
    // differ from the selling rate because input and output supplies are
    // rated independently.
    @Column(name = "purchase_tax_rate", nullable = false, precision = 5, scale = 2)
    private BigDecimal purchaseTaxRate = BigDecimal.ZERO;

    // Whether input tax credit on this product's purchase GST is
    // recoverable. Only affects cost basis / profit, never the price paid.
    @Column(name = "itc_eligible", nullable = false)
    private boolean itcEligible = false;

    @Column(name = "hsn_code", length = 8)
    private String hsnCode;

    // Issue #41: products referenced by sales history are archived instead
    // of deleted so invoices and returns keep their product reference.
    @Column(nullable = false)
    private boolean archived = false;

    @Column(name = "archived_at")
    private LocalDateTime archivedAt;

    @Column(name = "created_at", updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    public Product() {
    }

    // Getters and Setters

    public Long getId() {
        return id;
    }

    public Business getBusiness() {
        return business;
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

    public boolean isArchived() {
        return archived;
    }

    public LocalDateTime getArchivedAt() {
        return archivedAt;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public LocalDateTime getUpdatedAt() {
        return updatedAt;
    }

    public void setBusiness(Business business) {
        this.business = business;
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
        this.taxRate = taxRate == null ? BigDecimal.ZERO : taxRate;
    }

    public void setPurchaseTaxRate(BigDecimal purchaseTaxRate) {
        this.purchaseTaxRate = purchaseTaxRate == null
                ? BigDecimal.ZERO
                : purchaseTaxRate;
    }

    public void setItcEligible(boolean itcEligible) {
        this.itcEligible = itcEligible;
    }

    public void setHsnCode(String hsnCode) {
        this.hsnCode = hsnCode;
    }

    public void setArchived(boolean archived) {
        this.archived = archived;
    }

    public void setArchivedAt(LocalDateTime archivedAt) {
        this.archivedAt = archivedAt;
    }

    public void setCreatedAt(LocalDateTime createdAt) {
        this.createdAt = createdAt;
    }

    public void setUpdatedAt(LocalDateTime updatedAt) {
        this.updatedAt = updatedAt;
    }
}