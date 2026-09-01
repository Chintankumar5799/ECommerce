package com.ecommerce.demo;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.vectorstore.mariadb.autoconfigure.MariaDbStoreAutoConfiguration;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.data.jpa.repository.config.EnableJpaAuditing;
import org.springframework.retry.annotation.EnableRetry;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;

// MariaDbStoreAutoConfiguration is excluded because we manually create the
// VectorStore bean in aiConfig.java, wired explicitly to the MariaDB DataSource.
// Without this exclude, Spring would try to use the @Primary PostgreSQL DataSource
// for the vector store, which fails because Postgres doesn't support MariaDB SQL syntax.
@SpringBootApplication(exclude = { MariaDbStoreAutoConfiguration.class })
@EnableJpaAuditing
@EnableMethodSecurity
@EnableRetry // for retrying
@EnableAsync // for mail and refund
@EnableCaching // for redis
// @MapperScan("com.ecommerce.demo.category.dao")
public class ECommerceApplication {

	private static final Logger logger = LoggerFactory.getLogger(ECommerceApplication.class);

	public static void main(String[] args) {

		SpringApplication.run(ECommerceApplication.class, args);
		logger.info("start of logger");

	}

}

// {"email":"Test@mail.com",
// "password":"Test@mail1234"
// }

// What we can build now (Hands-on coding, no testing or flow diagrams):
// Since you want to write some real features instead of tracing request flows
// or running tests, here are a few concrete, fun things we can build from
// scratch together:

// 🎟️ Coupon & Promo Code System:

// What it does: Add support for promo codes (e.g., SUMMER20 for 20% off) during
// checkout.
// What we'll write: A new Coupon entity, a controller to validate a code, and
// updates to the OrderService checkout logic to apply it.
// 📦 Real-time Inventory/Stock Deductions:

// What it does: When an order is placed, automatically subtract the purchased
// quantity from the ProductVariants table. If the item goes to 0, mark it
// out-of-stock and block checkouts for it.
// What we'll write: Simple database transactional update code.
// 📧 Email Notifications (Order Receipt / Welcome Email):

// What it does: Automatically trigger a real confirmation email when a user
// completes their order or registers.
// What we'll write: Integrate Spring Mail (JavaMailSender) to send SMTP emails.
// 👤 User Profile & Address Manager:

// What it does: Let users add, update, and manage multiple shipping addresses
// or update their profile details.
// What we'll write: Simple profile controller endpoints and database saves.
