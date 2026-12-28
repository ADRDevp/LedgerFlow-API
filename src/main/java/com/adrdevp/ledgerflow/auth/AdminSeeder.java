package com.adrdevp.ledgerflow.auth;

import com.adrdevp.ledgerflow.config.LedgerFlowProperties;
import com.adrdevp.ledgerflow.user.Role;
import com.adrdevp.ledgerflow.user.User;
import com.adrdevp.ledgerflow.user.UserRepository;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.Locale;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Bootstraps the privileged ADMIN account strictly from environment variables and optionally
 * seeds a non-privileged demo USER in the {@code dev} profile. Passwords are never hardcoded or logged.
 */
@Component
@Order(2)
public class AdminSeeder implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(AdminSeeder.class);
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final LedgerFlowProperties properties;
    private final Environment environment;

    public AdminSeeder(
            UserRepository userRepository,
            PasswordEncoder passwordEncoder,
            LedgerFlowProperties properties,
            Environment environment
    ) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.properties = properties;
        this.environment = environment;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        seedAdminIfConfigured();
        seedDevDemoUserIfEnabled();
    }

    private void seedAdminIfConfigured() {
        LedgerFlowProperties.Admin adminProps = properties.admin();
        if (adminProps == null || isBlank(adminProps.email()) || isBlank(adminProps.password())) {
            log.info("ADMIN_EMAIL/ADMIN_PASSWORD not configured; skipping ADMIN bootstrap");
            return;
        }

        String email = adminProps.email().trim().toLowerCase(Locale.ROOT);
        String encodedPassword = passwordEncoder.encode(adminProps.password());

        userRepository.findByEmailIgnoreCase(email).ifPresentOrElse(
                existing -> {
                    existing.setRole(Role.ADMIN);
                    existing.setEnabled(true);
                    existing.setPasswordHash(encodedPassword);
                    userRepository.save(existing);
                    log.info("Updated bootstrap ADMIN account for {}", email);
                },
                () -> {
                    User admin = new User(
                            UUID.randomUUID(),
                            "LedgerFlow Administrator",
                            email,
                            encodedPassword,
                            Role.ADMIN,
                            true,
                            Instant.now()
                    );
                    userRepository.save(admin);
                    log.info("Created bootstrap ADMIN account for {}", email);
                }
        );
    }

    private void seedDevDemoUserIfEnabled() {
        LedgerFlowProperties.DevDemo demoProps = properties.devDemo();
        if (demoProps == null || !demoProps.enabled() || !environment.acceptsProfiles(Profiles.of("dev"))) {
            return;
        }
        if (isBlank(demoProps.email())) {
            return;
        }

        String email = demoProps.email().trim().toLowerCase(Locale.ROOT);
        if (userRepository.existsByEmailIgnoreCase(email)) {
            return;
        }

        String rawPassword = isBlank(demoProps.password()) ? generateRandomPassword() : demoProps.password();
        User demoUser = new User(
                UUID.randomUUID(),
                "LedgerFlow Demo User",
                email,
                passwordEncoder.encode(rawPassword),
                Role.USER,
                true,
                Instant.now()
        );
        userRepository.save(demoUser);
        if (isBlank(demoProps.password())) {
            log.info("Seeded dev demo USER account {} with generated random password (set DEV_DEMO_PASSWORD to customize)", email);
        } else {
            log.info("Seeded dev demo USER account {}", email);
        }
    }

    private String generateRandomPassword() {
        byte[] bytes = new byte[18];
        SECURE_RANDOM.nextBytes(bytes);
        return "Lf!" + Base64.getUrlEncoder().withoutPadding().encodeToString(bytes) + "9a";
    }

    private boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
