package com.codelensai.backend;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.codelensai.backend.entity.*;
import com.codelensai.backend.exceptions.GithubException;
import com.codelensai.backend.exceptions.NotFoundException;
import com.codelensai.backend.repository.*;
import com.codelensai.backend.security.AppUserPrincipal;
import com.codelensai.backend.services.RepositoryImportService;
import com.codelensai.backend.services.github.GithubApiClient;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.crypto.encrypt.TextEncryptor;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

@SpringBootTest
@Transactional
class RepositoryImportTests {
    @Autowired UserRepository users;
    @Autowired RepositoryRepository synced;
    @Autowired SharedRepositoryRepository shared;
    @Autowired RepositoryImportRepository links;
    @Autowired RepositoryImportService service;
    @Autowired TextEncryptor encryptor;
    @MockitoBean GithubApiClient github;
    private MockMvc mvc;
    private final long githubId = ThreadLocalRandom.current().nextLong(1_000_000_000_000L, 2_000_000_000_000L);
    private static final String BASE = "/api/repos";
    private static final String BODY = "{\"owner\":\"other\",\"repo\":\"demo\"}";

    @BeforeEach
    void setup(@Autowired WebApplicationContext context) {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        when(github.getRepository("fixture", "other", "demo")).thenReturn(metadata("other", "demo"));
    }

    private User user() {
        String name = "test-" + UUID.randomUUID();
        return users.saveAndFlush(User.builder().githubId(-ThreadLocalRandom.current().nextLong(1, Long.MAX_VALUE))
                .githubUsername(name).displayName(name).accessToken(encryptor.encrypt("fixture")).build());
    }

    private RequestPostProcessor as(User user) {
        var principal = new AppUserPrincipal(user, Map.of());
        return authentication(UsernamePasswordAuthenticationToken.authenticated(principal, null, principal.getAuthorities()));
    }

    private Map<String, Object> metadata(String owner, String name) {
        var result = new HashMap<String, Object>();
        result.put("id", githubId);
        result.put("owner", Map.of("login", owner, "avatar_url", "https://avatars.githubusercontent.com/u/1"));
        result.put("name", name);
        result.put("full_name", owner + "/" + name);
        result.put("html_url", "https://github.com/" + owner + "/" + name);
        result.put("private", false);
        result.put("visibility", "public");
        result.put("stargazers_count", 12);
        result.put("forks_count", 2);
        result.put("size", 140);
        result.put("updated_at", "2026-01-02T00:00:00Z");
        result.put("default_branch", "main");
        return result;
    }

    @Test
    void importsAuthoritativePublicDataOnce() throws Exception {
        var a = user();
        mvc.perform(post(BASE + "/import").with(as(a)).contentType("application/json")
                .content(BODY.replace("}", ",\"stars\":999,\"indexStatus\":\"READY\"}")))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.stars").value(12))
                .andExpect(jsonPath("$.importedAt").exists()).andExpect(jsonPath("$.indexStatus").value("NOT_INDEXED"));
        mvc.perform(post(BASE + "/import").with(as(a)).contentType("application/json").content(BODY))
                .andExpect(status().isOk());
        mvc.perform(get(BASE + "?refresh=false").with(as(a))).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].fullName").value("other/demo"));
    }

    @Test
    void organizationAndTwoIndependentImports() throws Exception {
        var a = user();
        var b = user();
        when(github.getRepository("fixture", "spring-projects", "spring-boot"))
                .thenReturn(metadata("spring-projects", "spring-boot"));
        var id = service.importPublic(a.getId(), "spring-projects", "spring-boot").repository().id();
        mvc.perform(get(BASE + "?importedOnly=true").with(as(b))).andExpect(jsonPath("$").isEmpty());
        mvc.perform(get(BASE + "/" + id).with(as(b))).andExpect(status().isNotFound());
        mvc.perform(delete(BASE + "/" + id).with(as(b))).andExpect(status().isNotFound());
        mvc.perform(post(BASE + "/" + id + "/refresh").with(as(b))).andExpect(status().isNotFound());
        verify(github, never()).getRepositoryById(anyString(), anyLong());
        assertEquals(id, service.importPublic(b.getId(), "spring-projects", "spring-boot").repository().id());
        mvc.perform(delete(BASE + "/" + id).with(as(a))).andExpect(status().isNoContent());
        links.flush();
        assertTrue(service.find(a.getId(), id).isEmpty());
        mvc.perform(get(BASE + "/" + id).with(as(b))).andExpect(status().isOk());
        service.remove(b.getId(), id);
        links.flush();
        assertTrue(shared.existsById(id));
    }

    @Test
    void refreshByStableIdPreservesIndexAndRejectsPrivateChanges() throws Exception {
        var a = user();
        var id = service.importPublic(a.getId(), "other", "demo").repository().id();
        var update = metadata("org", "renamed");
        update.put("stargazers_count", 42);
        var hidden = metadata("private-owner", "secret");
        hidden.put("private", true);
        when(github.getRepositoryById("fixture", githubId)).thenReturn(update).thenReturn(hidden);
        String path = BASE + "/" + id + "/refresh";
        mvc.perform(post(path).with(as(a))).andExpect(status().isOk())
                .andExpect(jsonPath("$.stars").value(42)).andExpect(jsonPath("$.fullName").value("org/renamed"))
                .andExpect(jsonPath("$.indexStatus").value("NOT_INDEXED"));
        mvc.perform(post(path).with(as(a))).andExpect(status().isNotFound());
        var result = service.find(a.getId(), id).orElseThrow();
        assertTrue(result.unavailable());
        assertEquals("org/renamed", result.fullName());
    }

    @Test
    void invalidOrAnonymous() throws Exception {
        mvc.perform(post(BASE + "/import").contentType("application/json").content(BODY))
                .andExpect(status().isUnauthorized());
        mvc.perform(post(BASE + "/import").with(as(user())).contentType("application/json")
                .content(BODY.replace("demo", "../secret"))).andExpect(status().isBadRequest());
        verifyNoInteractions(github);
    }

    @Test
    void errorsNeverCreateImports() throws Exception {
        var a = user();
        var hidden = metadata("other", "demo");
        hidden.put("visibility", "private");
        when(github.getRepository("fixture", "other", "demo")).thenReturn(hidden)
                .thenThrow(new NotFoundException("Missing")).thenThrow(GithubException.upstream());
        for (int code : new int[]{404, 404, 502}) {
            mvc.perform(post(BASE + "/import").with(as(a)).contentType("application/json").content(BODY))
                    .andExpect(status().is(code));
        }
        assertTrue(shared.findByGithubRepoId(githubId).isEmpty());
    }

    @Test
    void privateSyncRemainsOwnerOnly() throws Exception {
        var a = user();
        var b = user();
        var data = metadata("other", "demo");
        data.put("private", true);
        when(github.listUserRepos("fixture")).thenReturn(List.of(data));
        mvc.perform(get(BASE + "?refresh=true").with(as(a))).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].isPrivate").value(true));
        var id = synced.findByUserIdAndGithubRepoId(a.getId(), githubId).orElseThrow().getId();
        mvc.perform(get(BASE + "/" + id).with(as(b))).andExpect(status().isNotFound());
        mvc.perform(get(BASE + "?refresh=false").with(as(b))).andExpect(jsonPath("$").isEmpty());
        mvc.perform(delete(BASE + "/" + id).with(as(a))).andExpect(status().isNotFound());
        assertTrue(shared.findByGithubRepoId(githubId).isEmpty());
    }

    @Test
    void sharedGithubIdConstraint(@Autowired com.codelensai.backend.services.github.DiscoveryService discovery) {
        var a = user();
        var metadata = discovery.publicByName(a.getId(), "other", "demo");
        shared.saveAndFlush(new SharedRepository(metadata));
        assertThrows(DataIntegrityViolationException.class, () -> shared.saveAndFlush(new SharedRepository(metadata)));
    }

    @Test
    void linkRequiresExistingRepository(@Autowired org.springframework.jdbc.core.JdbcTemplate jdbc) {
        var a = user();
        assertThrows(DataIntegrityViolationException.class, () -> jdbc.update("""
                insert into repository_imports (id, user_id, repository_id, imported_at, updated_at, unavailable)
                values (?, ?, ?, now(), now(), false)
                """, UUID.randomUUID(), a.getId(), UUID.randomUUID()));
    }

    @Test
    void uniqueLinkConstraint() {
        var a = user();
        service.importPublic(a.getId(), "other", "demo");
        links.flush();
        var repo = shared.findByGithubRepoId(githubId).orElseThrow();
        assertThrows(DataIntegrityViolationException.class, () -> links.saveAndFlush(new RepositoryImport(a, repo)));
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void simultaneousImportsCommitOnlyOneLink() throws Exception {
        var a = user();
        try (var pool = Executors.newFixedThreadPool(4)) {
            var gate = new CyclicBarrier(4);
            Callable<RepositoryImportService.Result> task = () -> {
                gate.await(10, TimeUnit.SECONDS);
                return service.importPublic(a.getId(), "other", "demo");
            };
            int created = 0;
            for (var future : pool.invokeAll(Collections.nCopies(4, task), 30, TimeUnit.SECONDS)) {
                if (future.get().created()) created++;
            }
            assertEquals(1, created);
            assertEquals(1, links.findByUserIdOrderByImportedAtDescIdAsc(a.getId()).size());
        } finally {
            links.deleteAll(links.findByUserIdOrderByImportedAtDescIdAsc(a.getId()));
            shared.findByGithubRepoId(githubId).ifPresent(shared::delete);
            users.deleteById(a.getId());
        }
    }
}
