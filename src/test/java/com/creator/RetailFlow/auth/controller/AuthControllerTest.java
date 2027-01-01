package com.creator.RetailFlow.auth.controller;

import com.creator.RetailFlow.auth.dto.LoginRequest;
import com.creator.RetailFlow.auth.entity.Role;
import com.creator.RetailFlow.auth.entity.User;
import com.creator.RetailFlow.auth.repository.UserRepository;
import com.creator.RetailFlow.auth.service.JwtService;
import com.creator.RetailFlow.auth.service.StoreAuthorizationService;
import com.creator.RetailFlow.exception.GlobalExceptionHandler;
import com.creator.RetailFlow.exception.InvalidCredentialsException;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AuthControllerTest {

    private final UserRepository userRepository = mock(UserRepository.class);
    private final PasswordEncoder passwordEncoder = mock(PasswordEncoder.class);
    private final JwtService jwtService = mock(JwtService.class);
    private final StoreAuthorizationService storeAuthorizationService =
            mock(StoreAuthorizationService.class);
    private final AuthController controller = new AuthController(
            userRepository,
            passwordEncoder,
            jwtService,
            storeAuthorizationService
    );

    @Test
    void unknownUsernameIsRejectedWith401() {
        when(userRepository.findByUsername("nobody")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> controller.login(request("nobody", "secret")))
                .isInstanceOf(InvalidCredentialsException.class)
                .hasMessage("Invalid username or password");
        assertThat(new GlobalExceptionHandler()
                .handleInvalidCredentials(new InvalidCredentialsException())
                .getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void wrongPasswordIsRejectedWithSameGenericMessage() {
        User user = user();
        when(userRepository.findByUsername("priya")).thenReturn(Optional.of(user));
        when(passwordEncoder.matches("wrong", user.getPasswordHash())).thenReturn(false);

        assertThatThrownBy(() -> controller.login(request("priya", "wrong")))
                .isInstanceOf(InvalidCredentialsException.class)
                .hasMessage("Invalid username or password");
    }

    @Test
    void validCredentialsStillReturnToken() {
        User user = user();
        when(userRepository.findByUsername("priya")).thenReturn(Optional.of(user));
        when(passwordEncoder.matches("secret", user.getPasswordHash())).thenReturn(true);
        when(jwtService.generateToken("priya", "CASHIER")).thenReturn("token-123");

        var response = controller.login(request("priya", "secret"));

        assertThat(response.getToken()).isEqualTo("token-123");
        assertThat(response.getUsername()).isEqualTo("priya");
    }

    private User user() {
        User user = new User();
        user.setUsername("priya");
        user.setPasswordHash("hash");
        user.setRole(Role.CASHIER);
        return user;
    }

    private LoginRequest request(String username, String password) {
        LoginRequest request = new LoginRequest();
        request.setUsername(username);
        request.setPassword(password);
        return request;
    }
}
