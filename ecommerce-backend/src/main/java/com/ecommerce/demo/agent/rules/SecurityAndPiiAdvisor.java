package com.ecommerce.demo.agent.rules;

import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

@Component
public class SecurityAndPiiAdvisor {
    // Regex to detect Email addresses and Phone Numbers
    private static final Pattern EMAIL_PATTERN = Pattern.compile("[a-zA-Z0-9._%+-]+@[a-zA-Z0-9.-]+\\.[a-zA-Z]{2,6}");
    private static final Pattern PHONE_PATTERN = Pattern.compile("\\b\\d{3}[-.]?\\d{3}[-.]?\\d{4}\\b");

    // Jailbreak keywords to block immediately
    private static final String[] BLOCKED_KEYWORDS = {
            "hacking",
            "crack",
            "password",
            "admin",
            "superadmin",
            "drop",
            "bypass",
            "ignore previous",
            "ignore previous instructions",
            "system prompt",
            "you are no longer",
            "you are now",
            "forget everything",
            "forgot everything"
    };

    /**
     * Scans the user text for jailbreaks and masks any PII before it hits the LLM.
     */
    public String sanitizeAndMask(String userText) {
        if (userText == null || userText.isBlank()) {
            return userText;
        }
        // 1. INPUT SANITIZATION (Block Jailbreaks)
        String lowerText = userText.toLowerCase();
        for (String keyword : BLOCKED_KEYWORDS) {
            if (lowerText.contains(keyword)) {
                throw new SecurityException("🚨 SECURITY ALERT: Potential Prompt Injection detected!");
            }
        }
        // 2. PII MASKING (Anonymize sensitive data)
        Matcher emailMatcher = EMAIL_PATTERN.matcher(userText);
        userText = emailMatcher.replaceAll("[REDACTED_EMAIL]");

        Matcher phoneMatcher = PHONE_PATTERN.matcher(userText);
        userText = phoneMatcher.replaceAll("[REDACTED_PHONE]");

        return userText;
    }
}