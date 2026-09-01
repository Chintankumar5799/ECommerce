package com.ecommerce.demo.payment.entity;

import com.ecommerce.demo.auth.entity.BaseEntity;
import com.ecommerce.demo.order.entity.Order;
import com.ecommerce.demo.order.entity.PaymentStatus;
import com.ecommerce.demo.order.entity.PaymentMethod;

import jakarta.persistence.*;

@Entity
@Table(name = "payment_transactions")
public class PaymentTransaction extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    // Link to the parent order — Many payments can belong to one order
    @ManyToOne
    @JoinColumn(name = "order_id", nullable = false)
    private Order order;

    // Stripe's PaymentIntent ID (e.g., pi_3abc123...)
    @Column(name = "stripe_payment_intent_id", unique = true)
    private String stripePaymentIntentId;

    // Stripe's Refund ID (e.g., re_3xyz...) — populated when refund is issued
    @Column(name = "stripe_refund_id")
    private String stripeRefundId;

    // Amount that was charged (in cents)
    private Long amount;

    // Currency used (e.g., "usd")
    private String currency;

    @Enumerated(EnumType.STRING)
    private PaymentStatus status; // PAID, FAILED, REFUNDED, REFUND_PENDING, etc.

    @Enumerated(EnumType.STRING)
    private PaymentMethod paymentMethod; // CARD, UPI, COD

    // Failure reason from Stripe (if payment failed)
    @Column(name = "failure_reason")
    private String failureReason;

    // --- Getters & Setters ---
    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Order getOrder() {
        return order;
    }

    public void setOrder(Order order) {
        this.order = order;
    }

    public String getStripePaymentIntentId() {
        return stripePaymentIntentId;
    }

    public void setStripePaymentIntentId(String stripePaymentIntentId) {
        this.stripePaymentIntentId = stripePaymentIntentId;
    }

    public String getStripeRefundId() {
        return stripeRefundId;
    }

    public void setStripeRefundId(String stripeRefundId) {
        this.stripeRefundId = stripeRefundId;
    }

    public Long getAmount() {
        return amount;
    }

    public void setAmount(Long amount) {
        this.amount = amount;
    }

    public String getCurrency() {
        return currency;
    }

    public void setCurrency(String currency) {
        this.currency = currency;
    }

    public PaymentStatus getStatus() {
        return status;
    }

    public void setStatus(PaymentStatus status) {
        this.status = status;
    }

    public PaymentMethod getPaymentMethod() {
        return paymentMethod;
    }

    public void setPaymentMethod(PaymentMethod paymentMethod) {
        this.paymentMethod = paymentMethod;
    }

    public String getFailureReason() {
        return failureReason;
    }

    public void setFailureReason(String failureReason) {
        this.failureReason = failureReason;
    }
}
