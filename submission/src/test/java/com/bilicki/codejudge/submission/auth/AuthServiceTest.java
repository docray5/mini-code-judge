package com.bilicki.codejudge.submission.auth;

import com.bilicki.codejudge.submission.common.ConflictException;
import com.bilicki.codejudge.submission.common.InvalidCredentialsException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AuthServiceTest {

    @Mock
    private UserRepository userRepository;

    @Mock
    private PasswordEncoder passwordEncoder;

    @Spy
    private UserMapper userMapper = new UserMapperImpl();

    @Mock
    private JwtService jwtService;

    @InjectMocks
    private AuthService authService;

    @Test
    void register_validRequest_normalizesUsernameHashesPasswordAndSavesUser() {
        UUID userId = UUID.randomUUID();
        when(userRepository.existsUserByUsername("john")).thenReturn(false);
        when(passwordEncoder.encode("secret123")).thenReturn("$2a$10$hashed");
        when(userRepository.save(any(User.class))).thenAnswer(inv -> {
            User saved = inv.getArgument(0);
            ReflectionTestUtils.setField(saved, "id", userId);
            return saved;
        });

        RegisterResponse response = authService.register(new RegisterRequest("  John  ", "secret123"));

        ArgumentCaptor<User> userCaptor = ArgumentCaptor.forClass(User.class);
        verify(userRepository).save(userCaptor.capture());
        User savedUser = userCaptor.getValue();

        assertThat(savedUser.getUsername()).isEqualTo("john");
        assertThat(savedUser.getPasswordHash()).isEqualTo("$2a$10$hashed");
        assertThat(savedUser.getRole()).isEqualTo(Role.USER);

        assertThat(response.userId()).isEqualTo(userId);
        assertThat(response.username()).isEqualTo("john");
    }

    @Test
    void register_duplicateUsername_throwsConflictException() {
        when(userRepository.existsUserByUsername("john")).thenReturn(true);

        assertThatThrownBy(() -> authService.register(new RegisterRequest("JOHN", "secret123")))
                .isInstanceOf(ConflictException.class)
                .hasMessage("Username is already taken");

        verify(userRepository, never()).save(any());
        verifyNoInteractions(passwordEncoder, jwtService);
    }

    @Test
    void login_validCredentials_normalizesUsernameAndReturnsToken() {
        User user = new User("john", "$2a$10$hashed", Role.USER);
        ReflectionTestUtils.setField(user, "id", UUID.randomUUID());

        when(userRepository.findByUsername("john")).thenReturn(Optional.of(user));
        when(passwordEncoder.matches("secret123", "$2a$10$hashed")).thenReturn(true);
        when(jwtService.generateToken(user)).thenReturn("jwt-token");
        when(jwtService.expirationSeconds()).thenReturn(3600L);

        LoginResponse response = authService.login(new LoginRequest("  John ", "secret123"));

        assertThat(response.accessToken()).isEqualTo("jwt-token");
        assertThat(response.expiresIn()).isEqualTo(3600L);
    }

    @Test
    void login_unknownUsername_throwsInvalidCredentialsException() {
        when(userRepository.findByUsername("ghost")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> authService.login(new LoginRequest("ghost", "secret123")))
                .isInstanceOf(InvalidCredentialsException.class)
                .hasMessage("Invalid username or password");

        verifyNoInteractions(passwordEncoder, jwtService);
    }

    @Test
    void login_wrongPassword_throwsInvalidCredentialsException() {
        User user = new User("john", "$2a$10$hashed", Role.USER);
        when(userRepository.findByUsername("john")).thenReturn(Optional.of(user));
        when(passwordEncoder.matches("wrongpass", "$2a$10$hashed")).thenReturn(false);

        assertThatThrownBy(() -> authService.login(new LoginRequest("john", "wrongpass")))
                .isInstanceOf(InvalidCredentialsException.class)
                .hasMessage("Invalid username or password");

        verifyNoInteractions(jwtService);
    }
}

