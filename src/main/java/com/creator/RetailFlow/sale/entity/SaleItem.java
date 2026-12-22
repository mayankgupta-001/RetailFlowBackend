package com.creator.RetailFlow.sale.entity;

import com.creator.RetailFlow.product.entity.Product;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.Column;

import java.math.BigDecimal;

@Entity
@Table(name = "sale_items")
public class SaleItem {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "sale_id", nullable = false)
    private Sale sale;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "product_id", nullable = false)
    private Product product;

    @Column(nullable = false)
    private String productName;

    @Column(nullable = false)
    private String barcode;

    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal price;

    /*
     * Cost snapshot for margin reporting. Null on lines recorded before
     * cost tracking existed, which reports render as "unknown" rather
     * than assuming the current product cost applied back then.
     */
    @Column(name = "cost_price", precision = 12, scale = 2)
    private BigDecimal costPrice;

    /*
     * Purchase-side GST snapshot. purchaseTaxRate is the rate baked into
     * costPrice, and itcEligible records whether that input GST was
     * recoverable for this sale. Legacy lines default to 0% and no ITC.
     */
    @Column(name = "purchase_tax_rate", nullable = false, precision = 5, scale = 2)
    private BigDecimal purchaseTaxRate = BigDecimal.ZERO;

    @Column(name = "itc_eligible", nullable = false)
    private boolean itcEligible = false;

    @Column(nullable = false)
    private Integer quantity;

    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal subtotal;

    /*
     * GST snapshot (issue #21). Stored per line so an issued invoice
     * never changes when a product's rate or HSN is edited later.
     */
    @Column(name = "tax_rate", precision = 5, scale = 2)
    private BigDecimal taxRate;

    @Column(name = "hsn_code", length = 8)
    private String hsnCode;

    @Column(name = "taxable_amount", precision = 12, scale = 2)
    private BigDecimal taxableAmount;

    @Column(name = "tax_amount", precision = 12, scale = 2)
    private BigDecimal taxAmount;

    @Column(name = "cgst_amount", precision = 12, scale = 2)
    private BigDecimal cgstAmount;

    @Column(name = "sgst_amount", precision = 12, scale = 2)
    private BigDecimal sgstAmount;

    /*
     * Per-line return cache. Pending counters reserve units and money
     * while an admin decides; approved counters drive reports and the
     * "returned" badges on an invoice.
     */
    @Column(name = "returned_quantity", nullable = false)
    private int returnedQuantity = 0;

    @Column(name = "pending_return_quantity", nullable = false)
    private int pendingReturnQuantity = 0;

    @Column(name = "refunded_amount", nullable = false, precision = 12, scale = 2)
    private BigDecimal refundedAmount = BigDecimal.ZERO;

    @Column(name = "refunded_taxable_amount", nullable = false, precision = 12, scale = 2)
    private BigDecimal refundedTaxableAmount = BigDecimal.ZERO;

    @Column(name = "refunded_tax_amount", nullable = false, precision = 12, scale = 2)
    private BigDecimal refundedTaxAmount = BigDecimal.ZERO;

    @Column(name = "refunded_cgst_amount", nullable = false, precision = 12, scale = 2)
    private BigDecimal refundedCgstAmount = BigDecimal.ZERO;

    @Column(name = "refunded_sgst_amount", nullable = false, precision = 12, scale = 2)
    private BigDecimal refundedSgstAmount = BigDecimal.ZERO;

    @Column(name = "restocked_quantity", nullable = false)
    private int restockedQuantity = 0;

    @Column(name = "pending_refund_amount", nullable = false, precision = 12, scale = 2)
    private BigDecimal pendingRefundAmount = BigDecimal.ZERO;

    @Column(name = "pending_taxable_amount", nullable = false, precision = 12, scale = 2)
    private BigDecimal pendingTaxableAmount = BigDecimal.ZERO;

    @Column(name = "pending_tax_amount", nullable = false, precision = 12, scale = 2)
    private BigDecimal pendingTaxAmount = BigDecimal.ZERO;

    @Column(name = "pending_cgst_amount", nullable = false, precision = 12, scale = 2)
    private BigDecimal pendingCgstAmount = BigDecimal.ZERO;

    @Column(name = "pending_sgst_amount", nullable = false, precision = 12, scale = 2)
    private BigDecimal pendingSgstAmount = BigDecimal.ZERO;

    public Long getId() {
        return id;
    }

    public Sale getSale() {
        return sale;
    }

    public void setSale(Sale sale) {
        this.sale = sale;
    }

    public Product getProduct() {
        return product;
    }

    public void setProduct(Product product) {
        this.product = product;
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
        this.purchaseTaxRate = purchaseTaxRate == null
                ? BigDecimal.ZERO
                : purchaseTaxRate;
    }

    public boolean isItcEligible() {
        return itcEligible;
    }

    public void setItcEligible(boolean itcEligible) {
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

    public BigDecimal getPendingRefundAmount() {
        return pendingRefundAmount;
    }

    public void setPendingRefundAmount(BigDecimal pendingRefundAmount) {
        this.pendingRefundAmount = pendingRefundAmount;
    }

    public BigDecimal getPendingTaxableAmount() {
        return pendingTaxableAmount;
    }

    public void setPendingTaxableAmount(BigDecimal pendingTaxableAmount) {
        this.pendingTaxableAmount = pendingTaxableAmount;
    }

    public BigDecimal getPendingTaxAmount() {
        return pendingTaxAmount;
    }

    public void setPendingTaxAmount(BigDecimal pendingTaxAmount) {
        this.pendingTaxAmount = pendingTaxAmount;
    }

    public BigDecimal getPendingCgstAmount() {
        return pendingCgstAmount;
    }

    public void setPendingCgstAmount(BigDecimal pendingCgstAmount) {
        this.pendingCgstAmount = pendingCgstAmount;
    }

    public BigDecimal getPendingSgstAmount() {
        return pendingSgstAmount;
    }

    public void setPendingSgstAmount(BigDecimal pendingSgstAmount) {
        this.pendingSgstAmount = pendingSgstAmount;
    }
}
