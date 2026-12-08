package com.pmd.user;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Base64;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.AbstractMockHttpServletRequestBuilder;

import com.jayway.jsonpath.JsonPath;
import com.pmd.auth.SessionCurrentUserProvider;

/** TC-06: editing the profile. Users come from fixture.sql (1 kaden, 2 bob). */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Sql("/fixture.sql")
class ProfileApiTest {

    static final int KADEN = 1;
    static final int BOB = 2;

    /** A real 1x1 PNG. */
    static final byte[] PNG = Base64.getDecoder().decode(
            "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mNkYAAAAAYAAjCB0C8AAAAASUVORK5CYII=");

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    PasswordEncoder passwords;

    // ---------------------------------------------------------------- reading

    @Test
    void meShowsTheProfileWithoutThePasswordHash() throws Exception {
        as(KADEN, get("/api/users/me"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.username").value("kaden"))
                .andExpect(jsonPath("$.name").value("Kaden Sheikh"))
                .andExpect(jsonPath("$.avatarUrl").isEmpty())
                .andExpect(jsonPath("$.passwordHash").doesNotExist());
    }

    @Test
    void notSignedInIs401() throws Exception {
        mvc.perform(get("/api/users/me")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/users/1/avatar")).andExpect(status().isUnauthorized());
    }

    // ---------------------------------------------------------------- name, username, bio, company

    @Test
    void updateChangesOnlyTheFieldsSent() throws Exception {
        patchMe(KADEN, """
                {"name":"  Kaden A. Sheikh ","bio":"Hello there","company":"UW-Eau Claire"}""")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Kaden A. Sheikh"))
                .andExpect(jsonPath("$.username").value("kaden"))
                .andExpect(jsonPath("$.bio").value("Hello there"))
                .andExpect(jsonPath("$.company").value("UW-Eau Claire"));

        patchMe(KADEN, """
                {"bio":"Changed"}""")
                .andExpect(jsonPath("$.bio").value("Changed"))
                .andExpect(jsonPath("$.company").value("UW-Eau Claire"))
                .andExpect(jsonPath("$.name").value("Kaden A. Sheikh"));
    }

    @Test
    void emptyBioAndCompanyClearThem() throws Exception {
        patchMe(KADEN, """
                {"bio":"Something","company":"Acme"}""").andExpect(status().isOk());
        patchMe(KADEN, """
                {"bio":"  ","company":""}""")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.bio").isEmpty())
                .andExpect(jsonPath("$.company").isEmpty());
    }

    @Test
    void companyIsFoundByNameOrCreatedOnce() throws Exception {
        patchMe(KADEN, """
                {"company":"Acme"}""").andExpect(jsonPath("$.company").value("Acme"));
        patchMe(BOB, """
                {"company":"ACME"}""").andExpect(jsonPath("$.company").value("Acme")); // same company

        assertThat(jdbc.sql("SELECT COUNT(*) FROM company").query(Integer.class).single()).isEqualTo(1);
        assertThat(jdbc.sql("SELECT COUNT(DISTINCT company_id) FROM user WHERE id IN (1, 2)").query(Integer.class)
                .single()).isEqualTo(1);
    }

    @Test
    void usernameCanChangeButMustStayUnique() throws Exception {
        patchMe(KADEN, """
                {"username":"kaden_2026"}""")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.username").value("kaden_2026"));
        patchMe(KADEN, """
                {"username":"KADEN_2026"}""").andExpect(status().isOk()); // own name, different case
        patchMe(KADEN, """
                {"username":"Bob"}""")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("USERNAME_TAKEN"));
        patchMe(KADEN, """
                {"username":"has space"}""")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("INVALID_USERNAME"));
    }

    @Test
    void invalidFieldsSaveNothing() throws Exception {
        patchMe(KADEN, """
                {"bio":"New bio","name":"   "}""")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("INVALID_NAME"));
        patchMe(KADEN, """
                {"bio":"%s"}""".formatted("x".repeat(501)))
                .andExpect(jsonPath("$.error").value("INVALID_BIO"));
        patchMe(KADEN, """
                {"company":"%s"}""".formatted("x".repeat(100)))
                .andExpect(jsonPath("$.error").value("INVALID_COMPANY"));

        as(KADEN, get("/api/users/me")).andExpect(jsonPath("$.bio").isEmpty());
    }

    // ---------------------------------------------------------------- password

    @Test
    void passwordChangeNeedsTheCurrentPassword() throws Exception {
        setPassword(KADEN, "old-password");

        changePassword(KADEN, "wrong-password", "new-password-1")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("WRONG_PASSWORD"));
        changePassword(KADEN, "old-password", "short")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("WEAK_PASSWORD"));
        changePassword(KADEN, "old-password", "new-password-1").andExpect(status().isNoContent());

        login("kaden@test.local", "old-password").andExpect(status().isUnauthorized());
        login("kaden@test.local", "new-password-1").andExpect(status().isOk());
    }

    // ---------------------------------------------------------------- profile picture

    @Test
    void pngUploadIsStoredAndServedBack() throws Exception {
        String json = uploadAvatar(KADEN, "me.png", "image/png", PNG)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.avatarUrl").isNotEmpty())
                .andReturn().getResponse().getContentAsString();
        String url = JsonPath.read(json, "$.avatarUrl");
        assertThat(url).startsWith("/api/users/1/avatar?v=");

        as(BOB, get(url)) // other users can see it too
                .andExpect(status().isOk())
                .andExpect(content().contentType("image/png"))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(content().bytes(PNG));
    }

    @Test
    void newPictureGetsANewUrl() throws Exception {
        String first = avatarUrlAfterUpload(KADEN);
        Thread.sleep(5);
        String second = avatarUrlAfterUpload(KADEN);
        assertThat(second).isNotEqualTo(first);
    }

    @Test
    void typeIsCheckedByContentNotName() throws Exception {
        uploadAvatar(KADEN, "fake.png", "image/png", "<script>alert(1)</script>".getBytes())
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(jsonPath("$.message").value("Profile pictures must be JPEG, PNG or WebP images"));
        uploadAvatar(KADEN, "real.txt", "text/plain", PNG).andExpect(status().isOk()); // PNG bytes, odd name: fine
    }

    @Test
    void tooLargePictureIsRefused() throws Exception {
        byte[] big = new byte[5 * 1024]; // test limit is 4 KB
        System.arraycopy(PNG, 0, big, 0, PNG.length);
        uploadAvatar(KADEN, "big.png", "image/png", big)
                .andExpect(status().isContentTooLarge())
                .andExpect(jsonPath("$.message").value("Profile pictures can be at most 4 KB"));
    }

    @Test
    void missingFileIs400() throws Exception {
        as(KADEN, multipart("/api/users/me/avatar"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("NO_FILE"));
    }

    @Test
    void pictureCanBeRemoved() throws Exception {
        uploadAvatar(KADEN, "me.png", "image/png", PNG).andExpect(status().isOk());
        as(KADEN, delete("/api/users/me/avatar"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.avatarUrl").isEmpty());
        as(BOB, get("/api/users/1/avatar")).andExpect(status().isNotFound());
    }

    // ---------------------------------------------------------------- helpers

    private ResultActions as(int userId, AbstractMockHttpServletRequestBuilder<?> request) throws Exception {
        return mvc.perform(request.header(SessionCurrentUserProvider.HEADER, userId));
    }

    private ResultActions patchMe(int userId, String json) throws Exception {
        return as(userId, patch("/api/users/me").contentType(MediaType.APPLICATION_JSON).content(json));
    }

    private ResultActions changePassword(int userId, String current, String next) throws Exception {
        return as(userId, put("/api/users/me/password").contentType(MediaType.APPLICATION_JSON)
                .content("{\"currentPassword\":\"%s\",\"newPassword\":\"%s\"}".formatted(current, next)));
    }

    private ResultActions login(String email, String password) throws Exception {
        return mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"%s\",\"password\":\"%s\"}".formatted(email, password)));
    }

    private ResultActions uploadAvatar(int userId, String name, String type, byte[] bytes) throws Exception {
        return as(userId, multipart("/api/users/me/avatar").file(new MockMultipartFile("file", name, type, bytes)));
    }

    private String avatarUrlAfterUpload(int userId) throws Exception {
        String json = uploadAvatar(userId, "me.png", "image/png", PNG).andReturn().getResponse().getContentAsString();
        return JsonPath.read(json, "$.avatarUrl");
    }

    private void setPassword(int userId, String password) {
        jdbc.sql("UPDATE user SET password_hash = :hash WHERE id = :id")
                .param("hash", passwords.encode(password)).param("id", userId).update();
    }
}
