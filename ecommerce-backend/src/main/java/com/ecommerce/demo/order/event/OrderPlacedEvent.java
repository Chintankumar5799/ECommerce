package com.ecommerce.demo.order.event;

public class OrderPlacedEvent {
    private final Long orderId;
    private final String recipientEmail;

    public OrderPlacedEvent(Long orderId, String recipientEmail) {
        this.orderId = orderId;
        this.recipientEmail = recipientEmail;
    }

    public Long getOrderId() {
        return orderId;
    }

    public String getRecipientEmail() {
        return recipientEmail;
    }
}
