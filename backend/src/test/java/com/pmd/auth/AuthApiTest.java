package com.pmd.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

/** TC-01 and sign-in: real sessions, no X-Dev-User-Id header. Users come from fixture.sql. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Sql("/fixture.sql")
class AuthApiTest {

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    PasswordEncoder passwords;

    private static final String NEW_USER = """
            {"name":"Test Case","username":"testcase","email":"TestCase@UWEC.edu","password":"testcase123"}""";

    // ---------------------------------------------------------------- create account

    @Test
    void registerCreatesAccountAndSignsIn() throws Exception {
        MockHttpSession session = new MockHttpSession();
        send(session, "/api/auth/register", NEW_USER)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.message").value("Account Created Successfully"))
                .andExpect(jsonPath("$.user.username").value("testcase"))
                .andExpect(jsonPath("$.user.email").value("testcase@uwec.edu")) // stored lower-case
                .andExpect(jsonPath("$.user.passwordHash").doesNotExist());

        mvc.perform(get("/api/auth/me").session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Test Case"));

        String hash = jdbc.sql("SELECT password_hash FROM user WHERE username = 'testcase'").query(String.class).single();
        assertThat(hash).isNotEqualTo("testcase123").startsWith("$2");
        assertThat(passwords.matches("testcase123", hash)).isTrue();
    }

    @Test
    void registerRejectsTakenEmailIgnoringCase() throws Exception {
        send(new MockHttpSession(), "/api/auth/register", """
                {"name":"Another","username":"another","email":"KADEN@test.local","password":"password123"}""")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("EMAIL_TAKEN"));
    }

    @Test
    void registerRejectsTakenUsernameIgnoringCase() throws Exception {
        send(new MockHttpSession(), "/api/auth/register", """
                {"name":"Another","username":"Kaden","email":"new@test.local","password":"password123"}""")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("USERNAME_TAKEN"));
    }

    @Test
    void registerValidatesEachField() throws Exception {
        expectRegisterError("""
                {"name":" ","username":"newbie","email":"n@test.local","password":"password123"}""", "INVALID_NAME");
        expectRegisterError("""
                {"name":"N","username":"no spaces","email":"n@test.local","password":"password123"}""", "INVALID_USERNAME");
        expectRegisterError("""
                {"name":"N","username":"ab","email":"n@test.local","password":"password123"}""", "INVALID_USERNAME");
        expectRegisterError("""
                {"name":"N","username":"newbie","email":"not-an-email","password":"password123"}""", "INVALID_EMAIL");
        expectRegisterError("""
                {"name":"N","username":"newbie","email":"n@test.local","password":"short"}""", "WEAK_PASSWORD");
        expectRegisterError("""
                {"name":"N","username":"newbie","email":"n@test.local","password":"%s"}""".formatted("x".repeat(73)),
                "PASSWORD_TOO_LONG");
        expectRegisterError("""
                {"name":"N","username":"newbie","email":"n@test.local"}""", "WEAK_PASSWORD");

        assertThat(jdbc.sql("SELECT COUNT(*) FROM user").query(Integer.class).single()).isEqualTo(4);
    }

    // ---------------------------------------------------------------- sign in / out

    @Test
    void loginWithRightPasswordStartsASession() throws Exception {
        MockHttpSession session = registered();
        send(session, "/api/auth/logout", "{}").andExpect(status().isNoContent());

        MockHttpSession fresh = new MockHttpSession();
        send(fresh, "/api/auth/login", """
                {"email":" TESTCASE@uwec.edu ","password":"testcase123"}""")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value("Signed in"))
                .andExpect(jsonPath("$.user.username").value("testcase"));

        mvc.perform(get("/api/auth/me").session(fresh)).andExpect(status().isOk());
    }

    @Test
    void wrongPasswordAndUnknownEmailGetTheSameAnswer() throws Exception {
        registered();
        send(new MockHttpSession(), "/api/auth/login", """
                {"email":"testcase@uwec.edu","password":"wrong-password"}""")
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error").value("BAD_CREDENTIALS"))
                .andExpect(jsonPath("$.message").value("Incorrect email or password"));
        send(new MockHttpSession(), "/api/auth/login", """
                {"email":"nobody@uwec.edu","password":"testcase123"}""")
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error").value("BAD_CREDENTIALS"))
                .andExpect(jsonPath("$.message").value("Incorrect email or password"));
        send(new MockHttpSession(), "/api/auth/login", "{}")
                .andExpect(status().isUnauthorized());
    }

    @Test
    void loginGivesTheSessionANewId() throws Exception {
        registered();
        MockHttpSession session = new MockHttpSession();
        String before = session.getId();
        send(session, "/api/auth/login", """
                {"email":"testcase@uwec.edu","password":"testcase123"}""").andExpect(status().isOk());
        assertThat(session.getId()).isNotEqualTo(before);
    }

    @Test
    void logoutEndsTheSession() throws Exception {
        MockHttpSession session = registered();
        send(session, "/api/auth/logout", "{}").andExpect(status().isNoContent());
        assertThat(session.isInvalid()).isTrue();
        send(new MockHttpSession(), "/api/auth/logout", "{}").andExpect(status().isNoContent());
    }

    @Test
    void signedInSessionWorksForTheFileApi() throws Exception {
        MockHttpSession session = registered();
        mvc.perform(get("/api/fs/projects").session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0)); // a brand-new user is in no project
    }

    @Test
    void withoutASessionMeIs401() throws Exception {
        mvc.perform(get("/api/auth/me"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error").value("NOT_LOGGED_IN"));
    }

    // ---------------------------------------------------------------- helpers

    private MockHttpSession registered() throws Exception {
        MockHttpSession session = new MockHttpSession();
        send(session, "/api/auth/register", NEW_USER).andExpect(status().isCreated());
        return session;
    }

    private void expectRegisterError(String json, String code) throws Exception {
        send(new MockHttpSession(), "/api/auth/register", json)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value(code));
    }

    private ResultActions send(MockHttpSession session, String url, String json) throws Exception {
        return mvc.perform(post(url)
                .session(session).contentType(MediaType.APPLICATION_JSON).content(json));
    }
}
