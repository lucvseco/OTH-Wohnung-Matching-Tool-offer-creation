package com.housing.oth_nest.controller;

import com.housing.oth_nest.dto.AuthResponse;
import com.housing.oth_nest.dto.DtoMapper;
import com.housing.oth_nest.dto.LoginRequest;
import com.housing.oth_nest.dto.RegisterRequest;
import com.housing.oth_nest.security.AuthenticatedUser;
import com.housing.oth_nest.security.SessionAuthenticationService;
import com.housing.oth_nest.service.AuthService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import jakarta.validation.Valid;
import org.springframework.security.authentication.InsufficientAuthenticationException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

//POST /auth/logout is handled by Spring Security itself (SecurityConfig), it ends the session and answers 204
@RestController
@RequestMapping("/auth")
@Tag(name = "auth-controller", description = "Session login with a cookie, the current user and registration")
public class AuthController {

    private final AuthService authService;
    private final SessionAuthenticationService sessionAuthentication;

    public AuthController(AuthService authService, SessionAuthenticationService sessionAuthentication) {
        this.authService = authService;
        this.sessionAuthentication = sessionAuthentication;
    }

    @PostMapping("/register")
    @Operation(summary = "Create a new student or employee account (needs a logged-in user)")
    public AuthResponse register(@Valid @RequestBody RegisterRequest request) {
        return authService.register(request);
    }

    //the only public endpoint: on success the response carries the session cookie,
    //a wrong email or password answers 401
    @PostMapping("/login")
    @Operation(summary = "Login with email and password, starts a session (JSESSIONID cookie)")
    public AuthResponse login(@Valid @RequestBody LoginRequest request,
                              HttpServletRequest httpRequest, HttpServletResponse httpResponse) {
        AuthenticatedUser user = sessionAuthentication.login(
                request.getEmail(), request.getPassword(), httpRequest, httpResponse);
        return AuthResponse.builder()
                .userId(user.getId())
                .name(user.getName())
                .email(user.getEmail())
                .role(user.getRole())
                .message("Login successful")
                .build();
    }

    //the frontend asks this after a page reload to find out whether its session cookie is still valid
    //(401 when not), read fresh from the database so a changed name or role shows up
    @GetMapping("/me")
    @Operation(summary = "The user of the current session")
    public AuthResponse me(@AuthenticationPrincipal AuthenticatedUser principal, HttpServletRequest request) {
        if (principal == null) {
            throw new InsufficientAuthenticationException("Please log in to continue.");
        }
        return authService.findUser(principal.getId())
                .map(user -> DtoMapper.toAuthResponse(user, "Authenticated"))
                .orElseThrow(() -> {
                    //the account was deleted while the session was open
                    HttpSession session = request.getSession(false);
                    if (session != null) {
                        session.invalidate();
                    }
                    return new InsufficientAuthenticationException("Your account no longer exists, please log in again.");
                });
    }
}
