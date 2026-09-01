package com.ecommerce.demo.order.event;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import com.ecommerce.demo.order.entity.Order;
import com.ecommerce.demo.order.entity.PaymentStatus;
import com.ecommerce.demo.order.repository.OrderRepository;
import com.ecommerce.demo.payment.service.StripeService;

@Component
public class OrderCancelledListener {
    private static final Logger log = LoggerFactory.getLogger(OrderCancelledListener.class);

    private final StripeService stripeService;
    private final OrderRepository orderRepository;
    private final com.ecommerce.demo.payment.repository.PaymentTransactionRepository paymentTransactionRepository;

    public OrderCancelledListener(StripeService stripeService, 
                                  OrderRepository orderRepository, 
                                  com.ecommerce.demo.payment.repository.PaymentTransactionRepository paymentTransactionRepository) {
        this.stripeService = stripeService;
        this.orderRepository = orderRepository;
        this.paymentTransactionRepository = paymentTransactionRepository;
    }

    @Async // Run on background thread pool
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT) // only run if DB commit succeeds
    public void handleOrderCancelled(OrderCancelledEvent event) {
        log.info("Starting async Stripe refund processing for order : {}", event.getOrderId());

        try {
            // Get the refund ID from our updated StripeService
            String refundId = stripeService.refundPayment(event.getTransactionId());

            // 1. Update order status to REFUNDED on success
            Order order = orderRepository.findById(event.getOrderId()).orElseThrow();
            order.setPaymentStatus(PaymentStatus.REFUNDED);
            orderRepository.save(order);
            
            // 2. Update the PaymentTransaction to REFUNDED and store the Refund ID
            paymentTransactionRepository.findByStripePaymentIntentId(event.getTransactionId())
                .ifPresent(transaction -> {
                    transaction.setStatus(PaymentStatus.REFUNDED);
                    transaction.setStripeRefundId(refundId);
                    paymentTransactionRepository.save(transaction);
                });

        } catch (Exception e) {
            log.error("Failed to complete async refund for order: {}. Error: {}", event.getOrderId(), e.getMessage());

            // Mark refund as failed so admins can manually review
            Order order = orderRepository.findById(event.getOrderId()).orElseThrow();
            order.setPaymentStatus(PaymentStatus.REFUND_FAILED);
            orderRepository.save(order);
            
            // Also mark the transaction as failed
            paymentTransactionRepository.findByStripePaymentIntentId(event.getTransactionId())
                .ifPresent(transaction -> {
                    transaction.setStatus(PaymentStatus.REFUND_FAILED);
                    paymentTransactionRepository.save(transaction);
                });
        }
    }

}
