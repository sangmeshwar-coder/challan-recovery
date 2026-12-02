package com.fortune4.challanrecovery.security;

import java.io.IOException;

import org.springframework.web.filter.OncePerRequestFilter;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

public class BlockBrowserNavigationFilter extends OncePerRequestFilter {

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain chain) throws ServletException, IOException {

        String fetchMode = request.getHeader("Sec-Fetch-Mode");
        String accept = request.getHeader("Accept");

        boolean isBrowserNavigation = "navigate".equalsIgnoreCase(fetchMode)
                || (accept != null && accept.contains("text/html"));

        if (isBrowserNavigation && request.getRequestURI().contains("/runs/")) {
            response.setStatus(HttpServletResponse.SC_NOT_FOUND);
            return;
        }
        chain.doFilter(request, response);
    }
}
