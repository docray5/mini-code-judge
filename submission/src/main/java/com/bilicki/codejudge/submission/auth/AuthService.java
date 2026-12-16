package com.bilicki.codejudge.submission.auth;

import com.bilicki.codejudge.submission.common.ConflictException;
import com.bilicki.codejudge.submission.common.InvalidCredentialsException;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Locale;

@Service
@RequiredArgsConstructor
public class AuthService {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final UserMapper userMapper;
    private final JwtService jwtService;

    @Transactional
    public RegisterResponse register(RegisterRequest request) {
        String username = request.username().trim().toLowerCase(Locale.ROOT);

        if (userRepository.existsUserByUsername(username)) {
            throw new ConflictException("Username");
        }

        User user = userRepository.save(new User(username, passwordEncoder.encode(request.password()), Role.USER));

        return userMapper.toRegisterResponse(user);
    }

    @Transactional(readOnly = true)
    public LoginResponse login(LoginRequest request) {
        String username = request.username().trim().toLowerCase(Locale.ROOT);

        User user = userRepository.findByUsername(username).orElseThrow(InvalidCredentialsException::new);

        if (!passwordEncoder.matches(request.password(), user.getPasswordHash())) {
            throw new InvalidCredentialsException();
        }

        return new LoginResponse(jwtService.generateToken(user), jwtService.expirationSeconds());
    }
}
