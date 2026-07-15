package com.gwhaitech.accountingfirm.auth.controller;

import com.gwhaitech.accountingfirm.auth.domain.User;
import com.gwhaitech.accountingfirm.auth.domain.UserRepository;
import com.gwhaitech.accountingfirm.auth.service.JwtCookieHelper;
import com.gwhaitech.accountingfirm.auth.service.JwtService;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(AuthController.class)
@Import(AuthControllerTest.TestSecurityConfig.class)
class AuthControllerTest {

    @TestConfiguration
    static class TestSecurityConfig {
        @Bean
        SecurityFilterChain testFilterChain(HttpSecurity http) throws Exception {
            http
                .csrf(csrf -> csrf.disable())
                .authorizeHttpRequests(auth -> auth
                    .requestMatchers("/oauth2/**", "/login/oauth2/**", "/api/auth/**").permitAll()
                    .requestMatchers("/api/**").authenticated()
                    .anyRequest().denyAll()
                )
                .exceptionHandling(ex -> ex
                    .authenticationEntryPoint((req, res, e) ->
                        res.sendError(jakarta.servlet.http.HttpServletResponse.SC_UNAUTHORIZED))
                );
            return http.build();
        }
    }

    @Autowired
    private MockMvc mockMvc;

    // These mocks satisfy JwtAuthFilter's constructor so it can be wired in context
    @MockitoBean
    private JwtService jwtService;

    @MockitoBean
    private UserRepository userRepository;

    @MockitoBean
    private JwtCookieHelper jwtCookieHelper;

    @MockitoBean
    private com.gwhaitech.accountingfirm.audit.service.AuditService auditService;

    @BeforeEach
    void setUpCookieMocks() {
        when(jwtCookieHelper.clearJwtCookie()).thenReturn(new Cookie("jwt", "") {{
            setMaxAge(0); setHttpOnly(true); setPath("/");
        }});
        when(jwtCookieHelper.buildJwtCookie(any(String.class))).thenAnswer(inv -> {
            Cookie c = new Cookie("jwt", inv.getArgument(0));
            c.setHttpOnly(true); c.setPath("/"); c.setMaxAge(86400);
            return c;
        });
    }

    private User testUser() {
        User user = new User();
        user.setId(1L); user.setEmail("test@example.com");
        user.setName("Test User"); user.setRole("USER");
        return user;
    }

    @Test
    void authenticatedUser_getMe_returns200WithUserDto() throws Exception {
        User user = testUser();
        UsernamePasswordAuthenticationToken auth = new UsernamePasswordAuthenticationToken(
            user, null, List.of(new SimpleGrantedAuthority("ROLE_USER"))
        );
        mockMvc.perform(get("/api/auth/me")
                .with(authentication(auth)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(1))
                .andExpect(jsonPath("$.email").value("test@example.com"))
                .andExpect(jsonPath("$.name").value("Test User"))
                .andExpect(jsonPath("$.role").value("USER"));
    }

    @Test
    void unauthenticated_getMe_returns401() throws Exception {
        mockMvc.perform(get("/api/auth/me"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void logout_clearsCookieAndReturns200() throws Exception {
        mockMvc.perform(post("/api/auth/logout")
                .with(user("test@example.com").roles("USER")))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.SET_COOKIE, org.hamcrest.Matchers.containsString("jwt=")))
                .andExpect(header().string(HttpHeaders.SET_COOKIE, org.hamcrest.Matchers.containsString("Max-Age=0")));
    }

    @Test
    void logout_withOurUserPrincipal_recordsAuthLogout() throws Exception {
        User user = testUser();
        UsernamePasswordAuthenticationToken auth = new UsernamePasswordAuthenticationToken(
            user, null, List.of(new SimpleGrantedAuthority("ROLE_USER")));

        mockMvc.perform(post("/api/auth/logout").with(authentication(auth)))
                .andExpect(status().isOk());

        org.mockito.Mockito.verify(auditService).record(
                org.mockito.ArgumentMatchers.eq(user),
                org.mockito.ArgumentMatchers.eq(com.gwhaitech.accountingfirm.audit.domain.AuditAction.AUTH_LOGOUT),
                org.mockito.ArgumentMatchers.eq(com.gwhaitech.accountingfirm.audit.domain.AuditResourceType.USER),
                org.mockito.ArgumentMatchers.eq(1L),
                org.mockito.ArgumentMatchers.isNull(),
                org.mockito.ArgumentMatchers.eq("Logout"),
                org.mockito.ArgumentMatchers.isNull(),
                org.mockito.ArgumentMatchers.isNull());
    }

    @Test
    void logout_withoutAuthentication_returns200AndRecordsNothing() throws Exception {
        mockMvc.perform(post("/api/auth/logout"))
                .andExpect(status().isOk());

        org.mockito.Mockito.verifyNoInteractions(auditService);
    }

    @Test
    void register_endpointRemoved_returns404() throws Exception {
        mockMvc.perform(post("/api/auth/register")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"fullName":"Alice","email":"alice@example.com",
                         "password":"secret123","confirmPassword":"secret123"}
                        """))
                .andExpect(status().isNotFound());
    }

    @Test
    void login_endpointRemoved_returns404() throws Exception {
        mockMvc.perform(post("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"email":"test@example.com","password":"secret123"}
                        """))
                .andExpect(status().isNotFound());
    }

    @Test
    void authenticatedUser_getMe_returnsLanguageField() throws Exception {
        User user = testUser();
        user.setLanguage("zh");
        UsernamePasswordAuthenticationToken auth = new UsernamePasswordAuthenticationToken(
            user, null, List.of(new SimpleGrantedAuthority("ROLE_USER"))
        );
        mockMvc.perform(get("/api/auth/me")
                .with(authentication(auth)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.language").value("zh"));
    }

    @Test
    void authenticatedUser_getMe_returnsNullLanguageForNewUser() throws Exception {
        User user = testUser();
        UsernamePasswordAuthenticationToken auth = new UsernamePasswordAuthenticationToken(
            user, null, List.of(new SimpleGrantedAuthority("ROLE_USER"))
        );
        mockMvc.perform(get("/api/auth/me")
                .with(authentication(auth)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.language").doesNotExist());
    }

    @Test
    void unauthenticated_patchLanguage_returns401() throws Exception {
        mockMvc.perform(patch("/api/auth/me/language")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"language":"zh"}
                        """))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void authenticatedUser_patchLanguage_returns204AndPersists() throws Exception {
        User user = testUser();
        when(userRepository.save(any(User.class))).thenAnswer(inv -> inv.getArgument(0));
        UsernamePasswordAuthenticationToken auth = new UsernamePasswordAuthenticationToken(
            user, null, List.of(new SimpleGrantedAuthority("ROLE_USER"))
        );
        mockMvc.perform(patch("/api/auth/me/language")
                .with(authentication(auth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"language":"zh"}
                        """))
                .andExpect(status().isNoContent());
    }
}
