package com.ecommerce.demo.payment.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import com.stripe.exception.StripeException;
import com.stripe.model.Refund;
import com.stripe.param.RefundCreateParams;

@Service
public class StripeService {
    private static final Logger log = LoggerFactory.getLogger(StripeService.class);

    public String refundPayment(String paymentIntentId) {
        try {
            RefundCreateParams params = RefundCreateParams.builder()
                    .setPaymentIntent(paymentIntentId)
                    .build();

            com.stripe.net.RequestOptions requestOptions = com.stripe.net.RequestOptions.builder()
                    .setIdempotencyKey(paymentIntentId + "-refund")
                    .build();

            Refund refund = Refund.create(params, requestOptions);
            log.info("Refund created for payment intent id : {}", paymentIntentId);
            
            return refund.getId();

        } catch (StripeException e) {
            log.error("Error refunding payment intent " + paymentIntentId, e.getMessage());
            throw new RuntimeException("Failed to refund payment: " + e.getMessage());
        }
    }
}
