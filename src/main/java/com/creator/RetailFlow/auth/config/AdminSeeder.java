package com.creator.RetailFlow.config;

import com.creator.RetailFlow.auth.entity.Role;
import com.creator.RetailFlow.auth.entity.User;
import com.creator.RetailFlow.auth.repository.UserRepository;
import com.creator.RetailFlow.business.entity.StoreMembership;
import com.creator.RetailFlow.business.entity.StoreRole;
import com.creator.RetailFlow.business.repository.BusinessRepository;
import com.creator.RetailFlow.business.repository.StoreMembershipRepository;
import com.creator.RetailFlow.business.repository.StoreRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
public class AdminSeeder implements CommandLineRunner {

    private final UserRepository userRepository;
    private final BusinessRepository businessRepository;
    private final StoreRepository storeRepository;
    private final StoreMembershipRepository storeMembershipRepository;
    private final PasswordEncoder passwordEncoder;
    private final String adminUsername;
    private final String adminPassword;

    public AdminSeeder(
            UserRepository userRepository,
            BusinessRepository businessRepository,
            StoreRepository storeRepository,
            StoreMembershipRepository storeMembershipRepository,
            PasswordEncoder passwordEncoder,
            @Value("${ADMIN_USERNAME}") String adminUsername,
            @Value("${ADMIN_PASSWORD}") String adminPassword
    ) {
        this.userRepository = userRepository;
        this.businessRepository = businessRepository;
        this.storeRepository = storeRepository;
        this.storeMembershipRepository = storeMembershipRepository;
        this.passwordEncoder = passwordEncoder;
        this.adminUsername = adminUsername;
        this.adminPassword = adminPassword;
    }

    @Override
    @Transactional
    public void run(String... args) {
        User admin = userRepository.findByUsername(adminUsername).orElse(null);

        if (admin == null) {
            admin = new User();
            admin.setUsername(adminUsername);
            admin.setPasswordHash(passwordEncoder.encode(adminPassword));
            admin.setRole(Role.ADMIN);
            admin = userRepository.save(admin);

            System.out.println(
                    "Created default admin account. Username: " + adminUsername
                            + " — change this password after first login."
            );
        }

        linkDefaultWorkspace(admin);
    }

    /*
     * The default business and store are created by the Flyway migration.
     * In a fresh database Flyway runs before this seeder, so the default
     * business has no owner yet. Link the seeded admin once those rows
     * exist; test schemas built by Hibernate simply have nothing to link.
     */
    private void linkDefaultWorkspace(User admin) {
        businessRepository.findFirstByOrderByIdAsc().ifPresent(business -> {
            if (business.getOwner() == null) {
                business.setOwner(admin);
                businessRepository.save(business);
            }

            storeRepository.findFirstByBusiness_IdOrderByIdAsc(business.getId())
                    .ifPresent(store -> {
                        if (!storeMembershipRepository.existsByUser_IdAndStore_Id(
                                admin.getId(),
                                store.getId()
                        )) {
                            StoreMembership membership = new StoreMembership();
                            membership.setUser(admin);
                            membership.setStore(store);
                            membership.setRole(StoreRole.BUSINESS_OWNER);
                            storeMembershipRepository.save(membership);
                        }
                    });
        });
    }
}
