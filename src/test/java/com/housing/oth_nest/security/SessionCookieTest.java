package com.housing.oth_nest.security;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.ActiveProfiles;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

//the cookie as the real servlet container (Tomcat) sends it to the browser, MockMvc doesn't set it
//own in-memory database, the seed users of the other H2 tests' database would be inserted twice
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "spring.datasource.url=jdbc:h2:mem:session-cookie;DB_CLOSE_DELAY=-1")
@ActiveProfiles("h2")
class SessionCookieTest {

    @Autowired
    private TestRestTemplate restTemplate;

    @Test
    void loginSetsAProtectedSessionCookieThatKeepsTheUserLoggedIn() {
        ResponseEntity<Map> login = restTemplate.postForEntity("/auth/login",
                Map.of("email", "anna.schmidt@stud.oth-regensburg.de", "password", "secure456"), Map.class);

        assertThat(login.getStatusCode()).isEqualTo(HttpStatus.OK);
        String setCookie = login.getHeaders().getFirst(HttpHeaders.SET_COOKIE);
        assertThat(setCookie)
                .startsWith(SecurityConfig.SESSION_COOKIE + "=")
                //JavaScript can't read it
                .containsIgnoringCase("HttpOnly")
                //other websites can't send requests with it
                .containsIgnoringCase("SameSite=Strict");

        //what the browser does after a page reload: same cookie, still logged in
        String cookie = setCookie.split(";", 2)[0];
        ResponseEntity<Map> me = exchange(HttpMethod.GET, "/auth/me", cookie);
        assertThat(me.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(me.getBody()).containsEntry("email", "anna.schmidt@stud.oth-regensburg.de");

        ResponseEntity<Map> logout = exchange(HttpMethod.POST, "/auth/logout", cookie);
        assertThat(logout.getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);

        //the old cookie no longer works
        assertThat(exchange(HttpMethod.GET, "/auth/me", cookie).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void anonymousRequestsGetNoCookie() {
        ResponseEntity<Map> response = restTemplate.getForEntity("/offers", Map.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(response.getHeaders().get(HttpHeaders.SET_COOKIE)).isNull();
    }

    private ResponseEntity<Map> exchange(HttpMethod method, String path, String cookie) {
        HttpHeaders headers = new HttpHeaders();
        headers.add(HttpHeaders.COOKIE, cookie);
        return restTemplate.exchange(path, method, new HttpEntity<>(headers), Map.class);
    }
}
