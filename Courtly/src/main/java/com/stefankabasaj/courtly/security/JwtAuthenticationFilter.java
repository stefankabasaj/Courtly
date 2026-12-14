package com.stefankabasaj.courtly.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.stefankabasaj.courtly.entity.User;
import com.stefankabasaj.courtly.dto.response.ErrorResponse;
import com.stefankabasaj.courtly.repository.UserRepository;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.lang.NonNull;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.WebAuthenticationDetailsSource;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;

@Component
@RequiredArgsConstructor
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    private static final String BEARER_PREFIX = "Bearer ";

    private final JwtService jwtService;
    private final UserRepository userRepository;
    private final ObjectMapper objectMapper;

    @Override
    protected void doFilterInternal(
            @NonNull HttpServletRequest request,
            @NonNull HttpServletResponse response,
            @NonNull FilterChain chain
    ) throws ServletException, IOException {

        String header = request.getHeader(HttpHeaders.AUTHORIZATION);

        if (header != null && header.startsWith(BEARER_PREFIX)
                && SecurityContextHolder.getContext().getAuthentication() == null) {

            // Invalid tokens leave the request unauthenticated; the security chain handles the response.
            try {
                jwtService.parseToken(header.substring(BEARER_PREFIX.length()))
                        .ifPresent(principal -> userRepository.findById(principal.userId())
                                .filter(User::isActive)
                                .filter(user -> user.getRole().name().equals(principal.role()))
                                .ifPresent(user -> authenticate(
                                        new AuthenticatedUser(user.getId(), user.getEmail(), user.getRole().name()), request)));
            } catch (DataAccessResourceFailureException | CannotCreateTransactionException ex) {
                SecurityContextHolder.clearContext();
                response.setStatus(HttpStatus.SERVICE_UNAVAILABLE.value());
                response.setContentType(MediaType.APPLICATION_JSON_VALUE);
                objectMapper.writeValue(response.getOutputStream(), ErrorResponse.of(
                        503, "Service Unavailable", "Authentication is temporarily unavailable.",
                        request.getRequestURI()));
                return;
            }
        }

        chain.doFilter(request, response);
    }

    private void authenticate(AuthenticatedUser principal, HttpServletRequest request) {
        UsernamePasswordAuthenticationToken authentication = new UsernamePasswordAuthenticationToken(
                principal,
                null,
                List.of(new SimpleGrantedAuthority("ROLE_" + principal.role()))
        );
        authentication.setDetails(new WebAuthenticationDetailsSource().buildDetails(request));
        SecurityContextHolder.getContext().setAuthentication(authentication);
    }
}
