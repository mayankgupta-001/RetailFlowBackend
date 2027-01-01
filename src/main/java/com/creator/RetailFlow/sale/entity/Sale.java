package com.creator.RetailFlow.sale.entity;

import com.creator.RetailFlow.business.entity.Store;
import jakarta.persistence.*;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Entity
@Table(name = "sales")
public class Sale {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true)
    private String invoiceNumber;

    /*
     * Store whose inventory was reduced to fulfil this sale and which owns
     * any later restock from a void or approved return.
     */
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "store_id", nullable = false)
    private Store store;

    @Column(nullable = false)
    private boolean voided = false;

    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal subtotal;

    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal discount = BigDecimal.ZERO;

    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal total;

    /*
     * GST snapshot (issue #21). Nullable: sales created before GST
     * support genuinely had no tax recorded, and render without a tax
     * block rather than a misleading 0.00.
     */
    @Column(name = "taxable_amount", precision = 12, scale = 2)
    private BigDecimal taxableAmount;

    @Column(name = "tax_amount", precision = 12, scale = 2)
    private BigDecimal taxAmount;

    @Column(name = "cgst_amount", precision = 12, scale = 2)
    private BigDecimal cgstAmount;

    @Column(name = "sgst_amount", precision = 12, scale = 2)
    private BigDecimal sgstAmount;

    /*
     * Cached return totals. Approved returns move money out of the sale;
     * pending requests reserve it without changing revenue yet. Keeping
     * the totals on the sale lets invoice reads and reports avoid a join
     * to the return tables.
     */
    @Column(name = "returned_total", nullable = false, precision = 12, scale = 2)
    private BigDecimal returnedTotal = BigDecimal.ZERO;

    @Column(name = "pending_return_total", nullable = false, precision = 12, scale = 2)
    private BigDecimal pendingReturnTotal = BigDecimal.ZERO;

    @Column(name = "refunded_taxable_amount", nullable = false, precision = 12, scale = 2)
    private BigDecimal refundedTaxableAmount = BigDecimal.ZERO;

    @Column(name = "refunded_tax_amount", nullable = false, precision = 12, scale = 2)
    private BigDecimal refundedTaxAmount = BigDecimal.ZERO;

    @Column(name = "refunded_cgst_amount", nullable = false, precision = 12, scale = 2)
    private BigDecimal refundedCgstAmount = BigDecimal.ZERO;

    @Column(name = "refunded_sgst_amount", nullable = false, precision = 12, scale = 2)
    private BigDecimal refundedSgstAmount = BigDecimal.ZERO;

    /*
     * Legacy summary field. Single-method sales keep their method here;
     * a sale split across multiple methods has null, while the complete
     * breakdown always lives in payments.
     */
    @Enumerated(EnumType.STRING)
    @Column(nullable = true)
    private PaymentMethod paymentMethod;

    /*
     * Username of the cashier who completed the sale, snapshotted at
     * checkout. Nullable: sales recorded before attribution existed have
     * no owner, and the analytics view groups them as "Unattributed"
     * instead of inventing a name.
     */
    @Column(name = "sold_by", length = 100)
    private String soldBy;

    @Column(nullable = false, updatable = false)
    private LocalDateTime createdAt;

    /*
     * Issued sale lines and payment rows are append-only snapshots, so
     * they cascade on persist but deliberately have no orphan removal.
     */
    @OneToMany(
            mappedBy = "sale",
            cascade = CascadeType.ALL
    )
    private List<SaleItem> items = new ArrayList<>();

    @OneToMany(
            mappedBy = "sale",
            cascade = CascadeType.ALL
    )
    private List<SalePayment> payments = new ArrayList<>();

    @PrePersist
    public void prePersist() {
        if (this.createdAt == null) {
            this.createdAt = LocalDateTime.now();
        }
    }

    // Getters and Setters

    public Long getId() {
        return id;
    }

    public String getInvoiceNumber() {
        return invoiceNumber;
    }

    public void setInvoiceNumber(String invoiceNumber) {
        this.invoiceNumber = invoiceNumber;
    }

    public Store getStore() {
        return store;
    }

    public void setStore(Store store) {
        this.store = store;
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

    public PaymentMethod getPaymentMethod() {
        return paymentMethod;
    }

    public void setPaymentMethod(PaymentMethod paymentMethod) {
        this.paymentMethod = paymentMethod;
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

    public List<SaleItem> getItems() {
        return items;
    }

    public void setItems(List<SaleItem> items) {
        this.items = items;
    }

    public List<SalePayment> getPayments() {
        return payments;
    }

    public void setPayments(List<SalePayment> payments) {
        this.payments = payments;
    }

    public boolean isVoided() {
        return voided;
    }

    public void setVoided(boolean voided) {
        this.voided = voided;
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
}