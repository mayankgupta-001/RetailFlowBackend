package com.creator.RetailFlow.business.repository;

import com.creator.RetailFlow.auth.entity.Role;
import com.creator.RetailFlow.auth.entity.User;
import com.creator.RetailFlow.auth.repository.UserRepository;
import com.creator.RetailFlow.business.entity.Business;
import com.creator.RetailFlow.business.entity.Store;
import com.creator.RetailFlow.business.entity.StoreMembership;
import com.creator.RetailFlow.business.entity.StoreRole;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/*
 * Guards the multi-store foundation mappings, repository queries, and
 * database uniqueness rules against H2. The Flyway migration itself is
 * exercised separately in MultiStoreMigrationTest.
 */
@DataJpaTest
@ActiveProfiles("test")
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:multi_store_repo_test;MODE=PostgreSQL;DB_CLOSE_DELAY=-1"
})
class MultiStoreFoundationRepositoryTest {

    @Autowired
    private BusinessRepository businessRepository;

    @Autowired
    private StoreRepository storeRepository;

    @Autowired
    private StoreMembershipRepository storeMembershipRepository;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private EntityManager entityManager;

    @Test
    void oneBusinessOwnsMultipleStoresWithStoreSpecificMemberships() {

        User admin = user("owner", Role.ADMIN);
        User cashier = user("priya", Role.CASHIER);

        Business business = new Business();
        business.setName("Acme Retail");
        business.setOwner(admin);
        businessRepository.saveAndFlush(business);

        Store main = store(business, "Main Store", "MAIN", true);
        Store branch = store(business, "Branch Store", "BRANCH", true);
        Store closed = store(business, "Old Store", "OLD", false);

        storeRepository.saveAllAndFlush(List.of(main, branch, closed));

        StoreMembership ownerMembership = membership(
                admin,
                main,
                StoreRole.BUSINESS_OWNER
        );
        StoreMembership cashierMembership = membership(
                cashier,
                main,
                StoreRole.CASHIER
        );
        StoreMembership stockerMembership = membership(
                cashier,
                branch,
                StoreRole.STOCKER
        );

        storeMembershipRepository.saveAllAndFlush(List.of(
                ownerMembership,
                cashierMembership,
                stockerMembership
        ));

        entityManager.clear();

        assertThat(businessRepository.findByOwner_IdOrderByNameAsc(admin.getId()))
                .extracting(Business::getName)
                .containsExactly("Acme Retail");
        assertThat(businessRepository.findFirstByOrderByIdAsc())
                .get()
                .extracting(Business::getId)
                .isEqualTo(business.getId());

        assertThat(storeRepository.findByBusiness_IdOrderByNameAsc(business.getId()))
                .extracting(Store::getCode)
                .containsExactly("BRANCH", "MAIN", "OLD");
        assertThat(storeRepository
                .findByBusiness_IdAndActiveTrueOrderByNameAsc(business.getId()))
                .extracting(Store::getCode)
                .containsExactly("BRANCH", "MAIN");
        assertThat(storeRepository.findByBusiness_IdAndCode(
                business.getId(),
                "MAIN"
        )).get().extracting(Store::getName).isEqualTo("Main Store");
        assertThat(storeRepository.findByIdAndBusiness_Id(
                branch.getId(),
                business.getId()
        )).isPresent();
        assertThat(storeRepository.findFirstByBusiness_IdOrderByIdAsc(
                business.getId()
        )).isPresent();

        List<StoreMembership> cashierMemberships =
                storeMembershipRepository.findByUser_IdOrderByStore_NameAsc(
                        cashier.getId()
                );

        assertThat(cashierMemberships)
                .extracting(StoreMembership::getRole)
                .containsExactly(StoreRole.STOCKER, StoreRole.CASHIER);
        assertThat(cashierMemberships)
                .allSatisfy(membership -> assertThat(
                        membership.getStore().getBusiness().getName()
                ).isEqualTo("Acme Retail"));

        assertThat(storeMembershipRepository.findByStore_IdOrderByUser_UsernameAsc(
                main.getId()
        )).extracting(membership -> membership.getUser().getUsername())
                .containsExactly("owner", "priya");
        assertThat(storeMembershipRepository.findByUser_IdAndStore_Id(
                cashier.getId(),
                branch.getId()
        )).get().extracting(StoreMembership::getRole)
                .isEqualTo(StoreRole.STOCKER);
        assertThat(storeMembershipRepository.existsByUser_IdAndStore_Id(
                cashier.getId(),
                closed.getId()
        )).isFalse();
    }

    @Test
    void storeCodeIsUniqueWithinBusinessButReusableAcrossBusinesses() {

        Business acme = business("Acme Retail");
        Business beta = business("Beta Traders");

        storeRepository.saveAndFlush(store(acme, "Acme Main", "MAIN", true));
        storeRepository.saveAndFlush(store(beta, "Beta Main", "MAIN", true));

        assertThat(storeRepository.existsByBusiness_IdAndCode(
                acme.getId(),
                "MAIN"
        )).isTrue();
        assertThat(storeRepository.findByBusiness_IdAndCode(
                beta.getId(),
                "MAIN"
        )).get().extracting(Store::getName).isEqualTo("Beta Main");

        Store duplicate = store(acme, "Acme Duplicate", "MAIN", true);

        assertThatThrownBy(() -> storeRepository.saveAndFlush(duplicate))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void membershipIsUniquePerUserAndStore() {

        User cashier = user("priya", Role.CASHIER);
        Business business = business("Acme Retail");

        Store main = store(business, "Main Store", "MAIN", true);
        storeRepository.saveAndFlush(main);

        storeMembershipRepository.saveAndFlush(membership(
                cashier,
                main,
                StoreRole.CASHIER
        ));

        StoreMembership duplicate = membership(
                cashier,
                main,
                StoreRole.STORE_ADMIN
        );

        assertThatThrownBy(
                () -> storeMembershipRepository.saveAndFlush(duplicate)
        ).isInstanceOf(DataIntegrityViolationException.class);
    }

    private User user(String username, Role role) {

        User user = new User();
        user.setUsername(username);
        user.setPasswordHash("hash-" + username);
        user.setRole(role);

        return userRepository.saveAndFlush(user);
    }

    private Business business(String name) {

        Business business = new Business();
        business.setName(name);

        return businessRepository.saveAndFlush(business);
    }

    private Store store(
            Business business,
            String name,
            String code,
            boolean active
    ) {

        Store store = new Store();
        store.setBusiness(business);
        store.setName(name);
        store.setCode(code);
        store.setAddress("12 Main Street\nKolkata");
        store.setPhone("9876543210");
        store.setActive(active);

        return store;
    }

    private StoreMembership membership(
            User user,
            Store store,
            StoreRole role
    ) {

        StoreMembership membership = new StoreMembership();
        membership.setUser(user);
        membership.setStore(store);
        membership.setRole(role);

        return membership;
    }
}
