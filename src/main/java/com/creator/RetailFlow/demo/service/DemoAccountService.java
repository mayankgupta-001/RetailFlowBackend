package com.creator.RetailFlow.demo.service;

import com.creator.RetailFlow.auth.entity.Role;
import com.creator.RetailFlow.auth.entity.User;
import com.creator.RetailFlow.auth.repository.UserRepository;
import com.creator.RetailFlow.demo.config.DemoSettings;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/*
 * Keeps the advertised demo login usable without touching business data.
 *
 * The demo account is part of the opt-in demo feature, not sample data.
 * Startup and reset both call this, so the credentials shown on the
 * login card always work even after a visitor edits the account.
 */
@Service
public class DemoAccountService {

    private static final Logger log =
            LoggerFactory.getLogger(DemoAccountService.class);

    private final DemoSettings settings;
    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;

    public DemoAccountService(
            DemoSettings settings,
            UserRepository userRepository,
            PasswordEncoder passwordEncoder
    ) {
        this.settings = settings;
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
    }

    @Transactional
    public void ensureDemoAccount() {

        if (!settings.isMode()) {
            return;
        }

        String username = settings.getUsername();
        User user = userRepository.findByUsername(username)
                .orElse(null);

        boolean created = user == null;
        boolean changed = created;

        if (created) {
            user = new User();
            user.setUsername(username);
        }

        if (created || user.getRole() != Role.ADMIN) {
            user.setRole(Role.ADMIN);
            changed = true;
        }

        if (created
                || user.getPasswordHash() == null
                || !passwordEncoder.matches(
                        settings.getPassword(),
                        user.getPasswordHash()
                )) {
            user.setPasswordHash(
                    passwordEncoder.encode(settings.getPassword())
            );
            changed = true;
        }

        if (changed) {
            userRepository.save(user);
            log.info(
                    "Demo account '{}' is ready",
                    username
            );
        }
    }
}
