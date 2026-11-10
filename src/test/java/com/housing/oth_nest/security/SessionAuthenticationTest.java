package com.housing.oth_nest.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.housing.oth_nest.model.User;
import com.housing.oth_nest.model.UserRole;
import com.housing.oth_nest.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.cookie;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

//the session login of SecurityConfig on the full application (H2 profile, users from data.sql)
//own in-memory database, the seed users of the other H2 tests' database would be inserted twice
@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:session-auth;DB_CLOSE_DELAY=-1")
@AutoConfigureMockMvc
@ActiveProfiles("h2")
class SessionAuthenticationTest {

    private static final String MAX = "max.mustermann@stud.oth-regensburg.de";
    private static final String MAX_PASSWORD = "password123";

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private ObjectMapper objectMapper;
    @Autowired
    private UserRepository userRepository;
    @Autowired
    private PasswordEncoder passwordEncoder;

    // ===== WITHOUT A SESSION =====

    @ParameterizedTest(name = "{0} {1}")
    @CsvSource({
            "GET,    /offers",
            "GET,    /offers/1",
            "GET,    /users",
            "GET,    /chats/user/1",
            "GET,    /notifications/user/1",
            "GET,    /applications/applicant/1",
            "PATCH,  /offers/1/deactivate",
            "GET,    /auth/me",
            "POST,   /auth/register",
            "GET,    /uploads/photo.jpg",
            "GET,    /swagger-ui/index.html",
            "GET,    /v3/api-docs",
            "GET,    /h2-console",
    })
    void everythingButTheLoginNeedsASession(String method, String path) throws Exception {
        MvcResult result = mockMvc.perform(request(HttpMethod.valueOf(method), path))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.detail").value("Please log in to continue."))
                .andReturn();

        //a rejected request must not open a session (no request cache, no cookie for anonymous visitors)
        assertThat(result.getRequest().getSession(false)).isNull();
    }

    // ===== LOGIN =====

    @Test
    void loginWithTheSeedUserStartsASession() throws Exception {
        MvcResult result = login(MAX, MAX_PASSWORD)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value(MAX))
                .andExpect(jsonPath("$.name").value("Max Mustermann"))
                .andExpect(jsonPath("$.role").value("STUDENT"))
                .andExpect(jsonPath("$.userId").isNumber())
                .andExpect(jsonPath("$.password").doesNotExist())
                .andReturn();

        MockHttpSession session = (MockHttpSession) result.getRequest().getSession(false);
        assertThat(session).isNotNull();

        //the session holds the user, but not the password hash
        SecurityContext context = (SecurityContext) session.getAttribute(
                HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY);
        AuthenticatedUser principal = (AuthenticatedUser) context.getAuthentication().getPrincipal();
        assertThat(principal.getEmail()).isEqualTo(MAX);
        assertThat(principal.getPassword()).isNull();
        assertThat(context.getAuthentication().getCredentials()).isNull();
        assertThat(principal.getAuthorities()).extracting(Object::toString).containsExactly("ROLE_STUDENT");
    }

    @Test
    void theSessionOpensTheProtectedEndpoints() throws Exception {
        MockHttpSession session = loggedInSession(MAX, MAX_PASSWORD);

        mockMvc.perform(get("/auth/me").session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value(MAX))
                .andExpect(jsonPath("$.role").value("STUDENT"));
        mockMvc.perform(get("/offers").session(session))
                .andExpect(status().isOk());
        mockMvc.perform(get("/users").session(session))
                .andExpect(status().isOk());
    }

    @ParameterizedTest(name = "{0} / {1}")
    @CsvSource({
            "max.mustermann@stud.oth-regensburg.de, wrong-password",
            "max.mustermann@stud.oth-regensburg.de, PASSWORD123",
            "nobody@stud.oth-regensburg.de,         password123",
            //the password of the other seed user
            "max.mustermann@stud.oth-regensburg.de, secure456",
    })
    void wrongCredentialsAreRejectedWithoutSayingWhichPartWasWrong(String email, String password) throws Exception {
        MvcResult result = login(email, password)
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.detail").value("Invalid email or password"))
                .andReturn();

        MockHttpSession session = (MockHttpSession) result.getRequest().getSession(false);
        if (session != null) {
            assertThat(session.getAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY)).isNull();
        }
    }

    @Test
    void incompleteLoginIsAValidationError() throws Exception {
        mockMvc.perform(post("/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"not-an-email\",\"password\":\"\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.email").exists())
                .andExpect(jsonPath("$.errors.password").exists());
    }

    //a session id someone got hold of before the login (session fixation) must not become a logged-in session
    @Test
    void loginGivesTheSessionANewId() throws Exception {
        MockHttpSession before = new MockHttpSession();
        String idBefore = before.getId();

        MvcResult result = mockMvc.perform(post("/auth/login")
                        .session(before)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(credentials(MAX, MAX_PASSWORD)))
                .andExpect(status().isOk())
                .andReturn();

        assertThat(result.getRequest().getSession(false).getId()).isNotEqualTo(idBefore);
    }

    //data.sql stores plain text, DataInitializer hashes it at startup so the login (BCrypt) works
    @Test
    void seedPasswordsAreStoredAsBcryptHashes() {
        User max = userRepository.findByEmail(MAX).orElseThrow();

        assertThat(max.getPassword()).isNotEqualTo(MAX_PASSWORD).startsWith("$2");
        assertThat(passwordEncoder.matches(MAX_PASSWORD, max.getPassword())).isTrue();
    }

    // ===== LOGOUT =====

    @Test
    void logoutEndsTheSession() throws Exception {
        MockHttpSession session = loggedInSession(MAX, MAX_PASSWORD);

        mockMvc.perform(post("/auth/logout").session(session))
                .andExpect(status().isNoContent())
                .andExpect(cookie().maxAge(SecurityConfig.SESSION_COOKIE, 0));

        assertThat(session.isInvalid()).isTrue();
        mockMvc.perform(get("/auth/me").session(session))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/offers").session(session))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void logoutWithoutASessionIsHarmless() throws Exception {
        mockMvc.perform(post("/auth/logout")).andExpect(status().isNoContent());
    }

    @Test
    void deletedAccountLosesItsSession() throws Exception {
        User user = userRepository.save(User.builder()
                .name("Temporary User")
                .email("temporary.user@stud.oth-regensburg.de")
                .password(passwordEncoder.encode("temporary-pass"))
                .role(UserRole.EMPLOYEE)
                .build());
        MockHttpSession session = loggedInSession(user.getEmail(), "temporary-pass");

        userRepository.deleteById(user.getId());

        mockMvc.perform(get("/auth/me").session(session))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.detail").value("Your account no longer exists, please log in again."));
        assertThat(session.isInvalid()).isTrue();
    }

    // ===== CORS (frontend on localhost:5173) =====

    @Test
    void frontendMayCallTheApiWithItsCookie() throws Exception {
        mockMvc.perform(options("/offers")
                        .header(HttpHeaders.ORIGIN, SecurityConfig.FRONTEND_ORIGIN)
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "GET"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, SecurityConfig.FRONTEND_ORIGIN))
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_CREDENTIALS, "true"));

        //the 401 of a missing session must still be readable by the frontend
        mockMvc.perform(get("/offers").header(HttpHeaders.ORIGIN, SecurityConfig.FRONTEND_ORIGIN))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, SecurityConfig.FRONTEND_ORIGIN));
    }

    @Test
    void otherOriginsAreRejected() throws Exception {
        mockMvc.perform(options("/auth/login")
                        .header(HttpHeaders.ORIGIN, "http://evil.example")
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "POST"))
                .andExpect(status().isForbidden())
                .andExpect(header().doesNotExist(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN));
    }

    // ===== HELPERS =====

    private ResultActions login(String email, String password) throws Exception {
        return mockMvc.perform(post("/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content(credentials(email, password)));
    }

    private MockHttpSession loggedInSession(String email, String password) throws Exception {
        MvcResult result = login(email, password).andExpect(status().isOk()).andReturn();
        return (MockHttpSession) result.getRequest().getSession(false);
    }

    private String credentials(String email, String password) throws Exception {
        return objectMapper.writeValueAsString(Map.of("email", email, "password", password));
    }
}
