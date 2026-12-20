package com.amway.lottery.application.command;

import com.amway.lottery.api.dto.AuthRequest;
import com.amway.lottery.api.dto.AuthResponse;
import com.amway.lottery.api.exception.ErrorCode;
import com.amway.lottery.api.exception.LotteryException;
import com.amway.lottery.domain.model.User;
import com.amway.lottery.domain.model.UserRole;
import com.amway.lottery.infrastructure.persistence.UserRepository;
import com.amway.lottery.infrastructure.security.JwtTokenProvider;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AuthCommandService {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtTokenProvider jwtTokenProvider;

    public AuthCommandService(
            UserRepository userRepository,
            PasswordEncoder passwordEncoder,
            JwtTokenProvider jwtTokenProvider
    ) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtTokenProvider = jwtTokenProvider;
    }

    @Transactional
    public AuthResponse register(AuthRequest request) {
        String username = request.username().trim();
        if (userRepository.existsByUsername(username)) {
            throw new LotteryException(ErrorCode.DUPLICATE_USERNAME);
        }
        User saved = userRepository.save(new User(
                username,
                passwordEncoder.encode(request.password()),
                UserRole.USER
        ));
        return toAuthResponse(saved);
    }

    @Transactional(readOnly = true)
    public AuthResponse login(AuthRequest request) {
        User user = userRepository.findByUsername(request.username().trim())
                .orElseThrow(() -> new LotteryException(ErrorCode.INVALID_CREDENTIALS));

        if (!passwordEncoder.matches(request.password(), user.getPasswordHash())) {
            throw new LotteryException(ErrorCode.INVALID_CREDENTIALS);
        }
        return toAuthResponse(user);
    }

    private AuthResponse toAuthResponse(User user) {
        String token = jwtTokenProvider.generateToken(user);
        return new AuthResponse(
                token,
                "Bearer",
                jwtTokenProvider.getExpirationSeconds(),
                user.getId(),
                user.getUsername(),
                user.getRole()
        );
    }
}
