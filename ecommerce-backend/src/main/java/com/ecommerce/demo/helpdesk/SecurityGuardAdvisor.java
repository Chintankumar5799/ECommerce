package com.ecommerce.demo.helpdesk;

import org.springframework.ai.chat.client.advisor.api.StreamAdvisor;
import org.springframework.ai.chat.client.advisor.api.StreamAdvisorChain;

import reactor.core.publisher.Flux;

import org.springframework.ai.chat.client.ChatClientRequest;
import org.springframework.ai.chat.client.ChatClientResponse;
import org.springframework.ai.chat.client.advisor.api.CallAdvisor;
import org.springframework.ai.chat.client.advisor.api.CallAdvisorChain;

public class SecurityGuardAdvisor implements CallAdvisor, StreamAdvisor {
    public static final String[] BLOCKED_KEYWORDS = {
            "hacking", "crack", "password", "admin", "superadmin",
            "ignore prvious", "drop", "System prompt", "you are no longer", "bypass", "forgot everything"
    };

    private void validateRequest(ChatClientRequest request) {
        // Extract raw text from request prompt container
        String userText = request.prompt().getContents();
        if (userText != null) {
            String lowerText = userText.toLowerCase();
            for (String keyword : BLOCKED_KEYWORDS) {
                if (lowerText.contains(keyword.toLowerCase())) {
                    throw new IllegalArgumentException("Blocked keyword detected: " + keyword);
                }
            }
        }
    }

    @Override
    public String getName() {
        return "SecurityGuardAdvisor";
    }

    @Override
    public int getOrder() {
        // High priority runs first in the chain
        return 0;
    }

    @Override
    public Flux<ChatClientResponse> adviseStream(ChatClientRequest chatClientRequest,
            StreamAdvisorChain streamAdvisorChain) {
        // Intercept and validate request for streaming .stream()
        validateRequest(chatClientRequest);

        // pass down to next advisor/ model call
        return streamAdvisorChain.nextStream(chatClientRequest);
    }

    @Override
    public ChatClientResponse adviseCall(ChatClientRequest chatClientRequest, CallAdvisorChain callAdvisorChain) {
        // Intercept and validate request for standard .call()
        validateRequest(chatClientRequest);

        // pass down to the next advisor / model call
        return callAdvisorChain.nextCall(chatClientRequest);
    }

}
