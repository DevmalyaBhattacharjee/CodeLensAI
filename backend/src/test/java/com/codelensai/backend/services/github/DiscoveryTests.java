package com.codelensai.backend.services.github;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.*;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.web.servlet.*;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.client.RestClient;

import com.codelensai.backend.controllers.GithubController;
import com.codelensai.backend.entity.Repository;
import com.codelensai.backend.entity.User;
import com.codelensai.backend.exceptions.BadRequestException;
import com.codelensai.backend.exceptions.GlobalExceptionHandler;
import com.codelensai.backend.repository.RepositoryRepository;
import com.codelensai.backend.security.AppUserPrincipal;
import com.codelensai.backend.security.CurrentUser;
import com.codelensai.backend.services.RepoService;
import com.codelensai.backend.services.UserService;

class DiscoveryTests {
    private static final String BASE = "https://api.github.com";
    private static final String PROFILE = """
            {"login":"other","type":"User","public_repos":101,"id":1,"email":"hidden",
             "html_url":"https://github.com/other","name":"Example","bio":"Public bio"}
            """;
    private static final String REPO = """
            {"id":2,"name":"demo","full_name":"other/demo","owner":{"login":"other"},
             "html_url":"https://github.com/other/demo","private":false,"visibility":"public",
             "stargazers_count":8,"forks_count":2,"size":30,"updated_at":"2026-01-01T00:00:00Z",
             "default_branch":"main","permissions":{"admin":true}}
            """;
    private final UUID id = UUID.randomUUID();
    private final UserService users = mock(UserService.class);
    private final RestClient.Builder builder = RestClient.builder();
    private final MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
    private final GithubApiClient api = new GithubApiClient(builder);
    private MockMvc mvc;

    @BeforeEach
    void setup() {
        var user = User.builder().id(id).accessToken("encrypted").build();
        when(users.requiredById(id)).thenReturn(user);
        when(users.decryptAccessToken(user)).thenReturn("test-token");
        var current = mock(CurrentUser.class);
        when(current.require()).thenReturn(new AppUserPrincipal(user, Map.of()));
        mvc = MockMvcBuilders.standaloneSetup(new GithubController(current, new DiscoveryService(api, users)))
                .setControllerAdvice(new GlobalExceptionHandler()).build();
    }

    @AfterEach
    void verifyRequests() {
        server.verify();
    }

    private ResultActions discover(String input) throws Exception {
        return mvc.perform(post("/api/github/discover").contentType(MediaType.APPLICATION_JSON)
                .content("{\"input\":\"" + input + "\"}"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"torvalds", " https://github.com/torvalds/ "})
    void profileSyntax(String value) {
        assertEquals(new GithubUrlParser.Target(GithubUrlParser.Type.PROFILE, "torvalds", null),
                GithubUrlParser.parse(value));
    }

    @ParameterizedTest
    @ValueSource(strings = {"torvalds/linux", "https://github.com/torvalds/linux.git/", " torvalds/linux/ "})
    void repositorySyntax(String value) {
        assertEquals(new GithubUrlParser.Target(GithubUrlParser.Type.REPOSITORY, "torvalds", "linux"),
                GithubUrlParser.parse(value));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "a--b", "-name", "a_b", "user/..", "a/.git", "a/b/tree/main",
            "https://github.com@evil.com/a", "https://github.com.evil.com/a", "https://github.com:443/a",
            "https://evil.com/a", "http://127.0.0.1", "a/%2e%2e", "a/b?x", "a/b#issue", "a//b", "a\\b"})
    void rejectsMalformed(String input) {
        assertThrows(BadRequestException.class, () -> GithubUrlParser.parse(input));
    }

    @Test
    void badRequestBeforeTokenLookup() throws Exception {
        discover("a/b/c").andExpect(status().isBadRequest());
        verifyNoInteractions(users);
    }

    @Test
    void organizationPaginates() throws Exception {
        server.expect(requestTo(BASE + "/users/other")).andExpect(header("Authorization", "Bearer test-token"))
                .andRespond(withSuccess(PROFILE.replace("User", "Organization"), MediaType.APPLICATION_JSON));
        String pages = BASE + "/orgs/other/repos?type=public&per_page=100&page=";
        String rows = java.util.stream.IntStream.rangeClosed(1, 100)
                .mapToObj(i -> REPO.replace("\"id\":2,", "\"id\":" + i + ","))
                .collect(java.util.stream.Collectors.joining(",", "[", "]"));
        server.expect(requestTo(pages + "1")).andRespond(withSuccess(rows, MediaType.APPLICATION_JSON)
                .header("Link", "<https://untrusted.example/page>; rel=\"next\""));
        server.expect(requestTo(pages + "2")).andRespond(withSuccess(
                "[" + REPO.replace("\"id\":2,", "\"id\":101,") + "]", MediaType.APPLICATION_JSON));
        discover("https://github.com/other").andExpect(status().isOk())
                .andExpect(jsonPath("$.profile.accountType").value("Organization"))
                .andExpect(jsonPath("$.profile.email").doesNotExist())
                .andExpect(jsonPath("$.repositories.length()").value(101))
                .andExpect(jsonPath("$.repositories[100].githubRepoId").value(101));
    }

    @Test
    void userFiltersNonPublic() throws Exception {
        server.expect(requestTo(BASE + "/users/other")).andRespond(withSuccess(PROFILE, MediaType.APPLICATION_JSON));
        server.expect(requestTo(BASE + "/users/other/repos?type=owner&per_page=100&page=1"))
                .andRespond(withSuccess("[" + REPO + ",{\"private\":true},{\"private\":false,\"visibility\":\"internal\"}]",
                        MediaType.APPLICATION_JSON));
        discover("other").andExpect(status().isOk()).andExpect(jsonPath("$.type").value("PROFILE"))
                .andExpect(jsonPath("$.repositories.length()").value(1));
    }

    @Test
    void directRepository() throws Exception {
        server.expect(requestTo(BASE + "/repos/other/demo")).andRespond(withSuccess(REPO, MediaType.APPLICATION_JSON));
        discover("other/demo.git").andExpect(status().isOk()).andExpect(jsonPath("$.type").value("REPOSITORY"))
                .andExpect(jsonPath("$.repository.stars").value(8))
                .andExpect(jsonPath("$.repository.permissions").doesNotExist());
    }

    @Test
    void privateRepoIsHidden() throws Exception {
        server.expect(requestTo(BASE + "/repos/other/demo"))
                .andRespond(withSuccess(REPO.replace("false", "true"), MediaType.APPLICATION_JSON));
        discover("other/demo").andExpect(status().isNotFound());
    }

    @ParameterizedTest
    @ValueSource(strings = {"other", "other/demo"})
    void missing(String input) throws Exception {
        server.expect(requestTo(BASE + (input.contains("/") ? "/repos/" : "/users/") + input))
                .andRespond(withResourceNotFound());
        discover(input).andExpect(status().isNotFound());
    }

    @ParameterizedTest
    @ValueSource(ints = {403, 429})
    void rateLimit(int code) throws Exception {
        server.expect(requestTo(BASE + "/users/other")).andRespond(withStatus(HttpStatus.valueOf(code))
                .header("X-RateLimit-Remaining", "0"));
        discover("other").andExpect(status().isTooManyRequests());
    }

    @Test
    void upstreamFailure() throws Exception {
        server.expect(requestTo(BASE + "/users/other")).andRespond(withServerError());
        discover("other").andExpect(status().isBadGateway());
    }

    @Test
    void existingSyncStillStoresPrivateMembership() {
        var storage = mock(RepositoryRepository.class);
        when(storage.save(any(Repository.class))).thenAnswer(invocation -> invocation.getArgument(0));
        server.expect(requestTo(org.hamcrest.Matchers.startsWith(BASE + "/user/repos?")))
                .andExpect(header("Authorization", "Bearer test-token"))
                .andRespond(withSuccess("[" + REPO.replace("false", "true") + "]", MediaType.APPLICATION_JSON));
        var result = new RepoService(storage, users, api).syncAndListRepos(id);
        assertTrue(result.getFirst().isPrivate());
        verify(storage).save(any(Repository.class));
    }
}
