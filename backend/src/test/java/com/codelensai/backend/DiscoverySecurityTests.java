package com.codelensai.backend;

import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.core.context.SecurityContextImpl;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.codelensai.backend.entity.User;
import com.codelensai.backend.security.AppUserPrincipal;
import com.codelensai.backend.services.UserService;
import com.codelensai.backend.services.github.GithubApiClient;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

@SpringBootTest
class DiscoverySecurityTests {
    @MockitoBean UserService users;
    @MockitoBean GithubApiClient github;

    @Test
    void authenticatedDiscoveryUsesSessionAndReturnsOnlyPublicFields(
            @Autowired WebApplicationContext context) throws Exception {
        var user = User.builder().id(UUID.randomUUID()).accessToken("encrypted").build();
        var principal = new AppUserPrincipal(user, Map.of());
        var auth = UsernamePasswordAuthenticationToken.authenticated(principal, null, principal.getAuthorities());
        when(users.requiredById(user.getId())).thenReturn(user);
        when(users.decryptAccessToken(user)).thenReturn("session-token");
        when(github.getProfile("session-token", "other")).thenReturn(Map.of(
                "id", 42, "login", "other", "html_url", "https://github.com/other",
                "type", "User", "public_repos", 0, "access_token", "session-token"));
        when(github.listPublicRepos("session-token", "other", false)).thenReturn(List.of());

        MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build()
                .perform(post("/api/github/discover").with(authentication(auth))
                        .contentType("application/json").content("{\"input\":\"other\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.profile.username").value("other"))
                .andExpect(jsonPath("$.profile.access_token").doesNotExist())
                .andExpect(jsonPath("$.repositories").isEmpty());
    }

    @Test
    void workspaceRestoresSessionAndLogsOut(@Autowired WebApplicationContext context) throws Exception {
        var mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        mvc.perform(get("/api/settings")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/auth/me")).andExpect(status().isUnauthorized());
        var user = User.builder().id(UUID.randomUUID()).githubUsername("reader").accessToken("encrypted").build();
        var principal = new AppUserPrincipal(user, Map.of());
        var auth = UsernamePasswordAuthenticationToken.authenticated(principal, null, principal.getAuthorities());
        var session = new MockHttpSession();
        session.setAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY, new SecurityContextImpl(auth));
        mvc.perform(get("/api/auth/me").session(session)).andExpect(status().isOk())
                .andExpect(jsonPath("$.githubUsername").value("reader"))
                .andExpect(jsonPath("$.accessToken").doesNotExist());
        mvc.perform(get("/api/settings").session(session)).andExpect(status().isOk())
                .andExpect(jsonPath("$.indexing.maxFiles").isNumber())
                .andExpect(jsonPath("$.chat.provider").isString())
                .andExpect(jsonPath("$.embeddings.provider").isString())
                .andExpect(jsonPath("$.chat.apiKey").doesNotExist())
                .andExpect(jsonPath("$.embeddings.accessToken").doesNotExist());
        mvc.perform(post("/api/auth/logout").session(session)).andExpect(status().isNoContent());
        org.junit.jupiter.api.Assertions.assertTrue(session.isInvalid());
        mvc.perform(get("/api/auth/me")).andExpect(status().isUnauthorized());
    }

    @Test
    void oauthFailureUsesFixedDestinations(@Autowired org.springframework.security.web.authentication.AuthenticationFailureHandler handler,
            @org.springframework.beans.factory.annotation.Value("${app.frontend-url}") String frontend) throws Exception {
        for (String code : List.of("access_denied", "invalid_state")) {
            var response = new org.springframework.mock.web.MockHttpServletResponse();
            handler.onAuthenticationFailure(new org.springframework.mock.web.MockHttpServletRequest(), response,
                    new org.springframework.security.oauth2.core.OAuth2AuthenticationException(code));
            org.junit.jupiter.api.Assertions.assertEquals(frontend + "/login?error=" +
                    (code.equals("access_denied") ? "cancelled" : "oauth_failed"), response.getRedirectedUrl());
        }
    }

    @Test
    void anonymousDiscoveryRequiresSignIn(@Autowired WebApplicationContext context) throws Exception {
        MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build()
                .perform(post("/api/github/discover").contentType("application/json")
                        .content("{\"input\":\"torvalds\"}"))
                .andExpect(status().isUnauthorized());
    }
}
