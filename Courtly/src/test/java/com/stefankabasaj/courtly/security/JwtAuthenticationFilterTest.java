package com.stefankabasaj.courtly.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.stefankabasaj.courtly.entity.User;
import org.springframework.dao.DataAccessResourceFailureException;
import com.stefankabasaj.courtly.repository.UserRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class JwtAuthenticationFilterTest {

    private final JwtService jwtService = mock(JwtService.class);
    private final UserRepository users = mock(UserRepository.class);
    private final JwtAuthenticationFilter filter = new JwtAuthenticationFilter(jwtService, users, new ObjectMapper().findAndRegisterModules());
    private final UUID id = UUID.randomUUID();

    @AfterEach
    void clearContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void rejectsDisabledAccount() throws Exception {
        authenticate(false, User.Role.ADMIN, "ADMIN");
        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
    }

    @Test
    void rejectsTokenWithOutdatedRole() throws Exception {
        authenticate(true, User.Role.USER, "ADMIN");
        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
    }

    @Test
    void acceptsActiveAccountWithCurrentRole() throws Exception {
        authenticate(true, User.Role.USER, "USER");
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        assertThat(authentication).isNotNull();
        assertThat(authentication.getPrincipal())
                .isEqualTo(new AuthenticatedUser(id, "current@example.com", "USER"));
    }

    @Test
    void rejectsDeletedAccount() throws Exception {
        when(jwtService.parseToken("token"))
                .thenReturn(Optional.of(new AuthenticatedUser(id, "old@example.com", "ADMIN")));
        when(users.findById(id)).thenReturn(Optional.empty());
        runFilter();
        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
    }

    @Test
    void unavailableDatabaseFailsClosedWithServiceUnavailable() throws Exception {
        when(jwtService.parseToken("token"))
                .thenReturn(Optional.of(new AuthenticatedUser(id, "old@example.com", "ADMIN")));
        when(users.findById(id)).thenThrow(new DataAccessResourceFailureException("internal database details"));
        var request = new MockHttpServletRequest();
        request.addHeader("Authorization", "Bearer token");
        var response = new MockHttpServletResponse();
        var chain = new MockFilterChain();

        filter.doFilter(request, response, chain);

        assertThat(response.getStatus()).isEqualTo(503);
        assertThat(response.getContentAsString()).contains("Authentication is temporarily unavailable")
                .doesNotContain("internal database details");
        assertThat(chain.getRequest()).isNull();
        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
    }

    private void authenticate(boolean active, User.Role role, String tokenRole) throws Exception {
        when(jwtService.parseToken("token"))
                .thenReturn(Optional.of(new AuthenticatedUser(id, "old@example.com", tokenRole)));
        when(users.findById(id)).thenReturn(Optional.of(User.builder()
                .id(id).email("current@example.com").role(role).active(active).build()));
        runFilter();
    }

    private void runFilter() throws Exception {
        var request = new MockHttpServletRequest();
        request.addHeader("Authorization", "Bearer token");
        filter.doFilter(request, new MockHttpServletResponse(), new MockFilterChain());
    }
}
