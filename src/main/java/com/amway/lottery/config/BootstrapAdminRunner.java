package com.amway.lottery.config;

import com.amway.lottery.domain.model.User;
import com.amway.lottery.domain.model.UserRole;
import com.amway.lottery.infrastructure.persistence.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

/**
 * 安全的啟動期管理員初始化器：
 * 僅當透過外部環境變數 / Kubernetes Secret 注入 {@code BOOTSTRAP_ADMIN_USERNAME} 與
 * {@code BOOTSTRAP_ADMIN_PASSWORD} 時才建立初始管理員帳號；
 * 程式碼與 Git Repo 內絕不寫死任何預設密碼（符合 OWASP 安全實務）。
 */
@Component
public class BootstrapAdminRunner implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(BootstrapAdminRunner.class);

    private final LotteryProperties properties;
    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;

    public BootstrapAdminRunner(
            LotteryProperties properties,
            UserRepository userRepository,
            PasswordEncoder passwordEncoder
    ) {
        this.properties = properties;
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
    }

    @Override
    public void run(ApplicationArguments args) {
        String username = properties.getBootstrap().getAdminUsername();
        String password = properties.getBootstrap().getAdminPassword();
        if (username == null || username.isBlank() || password == null || password.isBlank()) {
            return;
        }
        if (!userRepository.existsByUsername(username)) {
            userRepository.save(new User(username, passwordEncoder.encode(password), UserRole.ADMIN));
            log.info("已依外部環境變數建立初始 ADMIN 帳號: {}", username);
        }
    }
}
