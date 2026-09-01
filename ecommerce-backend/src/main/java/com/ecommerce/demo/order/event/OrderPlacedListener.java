package com.ecommerce.demo.order.event;

import com.ecommerce.demo.order.event.OrderPlacedEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import jakarta.mail.internet.MimeMessage;

@Component
public class OrderPlacedListener {

    private static final Logger log = LoggerFactory.getLogger(OrderPlacedListener.class);
    private final JavaMailSender mailSender;

    public OrderPlacedListener(JavaMailSender mailSender) {
        this.mailSender = mailSender;
    }

    @Async // Run in background thread pool
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT) // Only run if DB transaction successfully
                                                                       // commits
    public void handleOrderPlaced(OrderPlacedEvent event) {
        log.info("Sending async order confirmation email for Order ID: {}", event.getOrderId());

        try {
            MimeMessage message = mailSender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(message, true, "UTF-8");

            helper.setTo(event.getRecipientEmail());
            helper.setSubject("Order Confirmed! Order #" + event.getOrderId());

            String htmlContent = "<h1>Thank you for your purchase!</h1>"
                    + "<p>We have successfully received your payment. Your order <strong>#"
                    + event.getOrderId() + "</strong> is now being processed.</p>"
                    + "<p>You will receive another update as soon as your items are shipped.</p>";

            helper.setText(htmlContent, true); // true indicates HTML content

            mailSender.send(message);
            log.info("Confirmation email sent successfully to {}", event.getRecipientEmail());

        } catch (Exception e) {
            log.error("Failed to send order confirmation email for Order ID: {}. Error: {}",
                    event.getOrderId(), e.getMessage());
        }
    }
}
