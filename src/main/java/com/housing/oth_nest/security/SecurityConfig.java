package com.housing.oth_nest.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.ProviderManager;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.annotation.web.configurers.RequestCacheConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.logout.HttpStatusReturningLogoutSuccessHandler;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.util.matcher.AntPathRequestMatcher;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.util.List;

//session login with a cookie: POST /auth/login checks email + password against the users table and stores the
//authenticated user in the HTTP session, the browser keeps the JSESSIONID cookie and sends it with every request.
//Everything except the login itself needs that session.
@Configuration
@EnableWebSecurity
public class SecurityConfig {

    //the React dev server, the only origin allowed to call the API with the session cookie
    public static final String FRONTEND_ORIGIN = "http://localhost:5173";

    //Servlet container default, also set in application.properties (server.servlet.session.cookie.name)
    public static final String SESSION_COOKIE = "JSESSIONID";

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http,
                                                   SecurityContextRepository securityContextRepository,
                                                   ObjectMapper objectMapper) throws Exception {
        ProblemDetailAuthenticationHandler problems = new ProblemDetailAuthenticationHandler(objectMapper);

        http
                //preflight and CORS headers before authentication, see corsConfigurationSource()
                .cors(Customizer.withDefaults())
                //the session cookie is SameSite=Strict (application.properties), so other sites can't send
                //requests with it; H2 console also needs CSRF off
                .csrf(AbstractHttpConfigurer::disable)
                .authorizeHttpRequests(auth -> auth
                        //the only public endpoint: the login page posts here
                        .requestMatchers(HttpMethod.POST, "/auth/login").permitAll()
                        //Spring Boot's error page, otherwise every error of a logged-in request turns into a 401
                        .requestMatchers("/error").permitAll()
                        .anyRequest().authenticated()
                )
                //where the logged-in user is kept between requests: the HTTP session
                .securityContext(context -> context.securityContextRepository(securityContextRepository))
                .sessionManagement(session -> session
                        .sessionCreationPolicy(SessionCreationPolicy.IF_REQUIRED)
                        //new session id on login, so a session id known before the login is worthless
                        .sessionFixation(fixation -> fixation.changeSessionId())
                )
                //POST /auth/logout ends the session and removes the cookie, answers 204
                .logout(logout -> logout
                        .logoutRequestMatcher(new AntPathRequestMatcher("/auth/logout", HttpMethod.POST.name()))
                        .invalidateHttpSession(true)
                        .clearAuthentication(true)
                        .deleteCookies(SESSION_COOKIE)
                        .logoutSuccessHandler(new HttpStatusReturningLogoutSuccessHandler(HttpStatus.NO_CONTENT))
                )
                //JSON 401/403 for the React app instead of a login form, a redirect or a Basic auth popup
                .exceptionHandling(exceptions -> exceptions
                        .authenticationEntryPoint(problems)
                        .accessDeniedHandler(problems)
                )
                .formLogin(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                //an API has no page to return to after login, and saving the request would open a session
                //for every anonymous request
                .requestCache(RequestCacheConfigurer::disable)
                //H2 console runs in a frame
                .headers(headers -> headers.frameOptions(frame -> frame.sameOrigin()));

        return http.build();
    }

    //checks the login against the users table (DatabaseUserDetailsService) with the BCrypt hashes
    @Bean
    public AuthenticationManager authenticationManager(UserDetailsService userDetailsService,
                                                       PasswordEncoder passwordEncoder) {
        DaoAuthenticationProvider provider = new DaoAuthenticationProvider();
        provider.setUserDetailsService(userDetailsService);
        provider.setPasswordEncoder(passwordEncoder);
        //ProviderManager erases the password (and the hash in AuthenticatedUser) after the login,
        //so the session never holds it
        return new ProviderManager(provider);
    }

    //shared by the filter chain (reads the session) and SessionAuthenticationService (writes it on login)
    @Bean
    public SecurityContextRepository securityContextRepository() {
        return new HttpSessionSecurityContextRepository();
    }

    //the frontend runs on another port, so the browser only sends the cookie and reads the answers
    //if the API allows that origin with credentials
    @Bean
    public CorsConfigurationSource corsConfigurationSource() {
        CorsConfiguration cors = new CorsConfiguration();
        cors.setAllowedOrigins(List.of(FRONTEND_ORIGIN));
        cors.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
        cors.setAllowedHeaders(List.of("*"));
        cors.setAllowCredentials(true);

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", cors);
        return source;
    }
}
