package com.ecommerce.demo.order.event;

public class OrderCancelledEvent {
    private final Long orderId;
    private final String transactionId;

    public OrderCancelledEvent(Long orderId, String transactionId) {
        this.orderId = orderId;
        this.transactionId = transactionId;
    }

    public Long getOrderId() {
        return orderId;
    }

    public String getTransactionId() {
        return transactionId;
    }
}
