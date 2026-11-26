package com.ecommerce.demo.config;

import java.io.IOException;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.web.servlet.server.Session.Cookie;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.oauth2.core.user.OAuth2User;
import org.springframework.security.web.authentication.AuthenticationSuccessHandler;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import io.jsonwebtoken.ExpiredJwtException;
import io.jsonwebtoken.MalformedJwtException;
import io.jsonwebtoken.SignatureException;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.FilterChain;

import com.ecommerce.demo.auth.controller.AuthController;
import com.ecommerce.demo.auth.dto.CustomUserPrincipal;
import com.ecommerce.demo.auth.service.TokenBlacklistService;

@Component
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    private final JwtUtil jwtUtil;

    private final TokenBlacklistService tokenService;

    public JwtAuthenticationFilter(JwtUtil jwtUtil, TokenBlacklistService tokenService) {
        this.jwtUtil = jwtUtil;
        this.tokenService = tokenService;
    }

    private static final Logger log = LoggerFactory.getLogger(JwtAuthenticationFilter.class);

    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {

        String token = null;
        String header = request.getHeader("Authorization");
        if (header != null && header.startsWith("Bearer ")) {
            log.info("Authorization header found");
            token = header.substring(7);

        } else if (request.getCookies() != null) {
            for (jakarta.servlet.http.Cookie cookie : request.getCookies()) {
                if ("accessToken".equals(cookie.getName())) {
                    token = cookie.getValue();
                    break;
                }
            }
        }

        if (token != null) {
            try {
                if (jwtUtil.validateToken(token)) {
                    String jti = jwtUtil.getJtiFromToken(token);
                    if (tokenService.isBlacklisted(jti)) {
                        log.warn("Attempt to use blacklisted token: {} ", jti);
                        response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
                        response.getWriter().write("{\"error\":\"Token is blacklisted\"}");
                        return;
                    }

                    CustomUserPrincipal principal = jwtUtil.getAuthentication(token); // set roles, username,
                    // etc.
                    UsernamePasswordAuthenticationToken auth = new UsernamePasswordAuthenticationToken(
                            principal, null, principal.getAuthorities());
                    SecurityContextHolder.getContext().setAuthentication(auth);

                    // logger.info("token is valid for {}",token.get
                    log.info("Token is valid");

                }
            } catch (ExpiredJwtException ex) {
                log.info("Token is Expired");
                response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
                response.getWriter().write("{\"error\":\"Token Expired\"}");
                return;
            } catch (SignatureException | MalformedJwtException ex) {
                log.info("Token validation failed");
                response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
                response.getWriter().write("{\"error\":\"Invalid Token\"}");
                return;
            }

        }

        chain.doFilter(request, response);
    }

}
