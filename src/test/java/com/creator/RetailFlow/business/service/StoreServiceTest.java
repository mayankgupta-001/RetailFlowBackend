package com.creator.RetailFlow.business.service;

import com.creator.RetailFlow.auth.entity.User;
import com.creator.RetailFlow.auth.repository.UserRepository;
import com.creator.RetailFlow.business.dto.CreateStoreRequest;
import com.creator.RetailFlow.business.entity.Business;
import com.creator.RetailFlow.business.entity.Store;
import com.creator.RetailFlow.business.repository.BusinessRepository;
import com.creator.RetailFlow.business.repository.StoreMembershipRepository;
import com.creator.RetailFlow.business.repository.StoreRepository;
import com.creator.RetailFlow.exception.DuplicateStoreCodeException;
import org.hibernate.exception.ConstraintViolationException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

import java.sql.SQLException;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class StoreServiceTest {

    @Mock
    private BusinessRepository businessRepository;

    @Mock
    private StoreRepository storeRepository;

    @Mock
    private StoreMembershipRepository storeMembershipRepository;

    @Mock
    private UserRepository userRepository;

    @InjectMocks
    private StoreService storeService;

    @BeforeEach
    void setUp() {

        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(
                        "owner",
                        null,
                        List.of(new SimpleGrantedAuthority("ROLE_ADMIN"))
                )
        );
    }

    @AfterEach
    void tearDown() {

        SecurityContextHolder.clearContext();
    }

    @Test
    void translatesStoreCodeUniqueViolationIntoDuplicateStoreCodeException() {

        stubOwnerAndBusiness();
        when(storeRepository.existsByBusiness_IdAndCode(10L, "MAIN"))
                .thenReturn(false);
        when(storeRepository.saveAndFlush(any(Store.class)))
                .thenThrow(integrityFailure(
                        new ConstraintViolationException(
                                "could not execute statement",
                                new SQLException(
                                        "duplicate key value violates unique "
                                                + "constraint",
                                        "23505"
                                ),
                                "uq_stores_business_code"
                        )
                ));

        assertThatThrownBy(() -> storeService.create(
                createRequest("Main Store", " main ")
        ))
                .isInstanceOf(DuplicateStoreCodeException.class)
                .hasMessage(
                        "Store code already exists in this business: MAIN"
                );
    }

    @Test
    void translatesUniqueViolationBySqlStateWhenHibernateNameIsMissing() {

        stubOwnerAndBusiness();
        when(storeRepository.existsByBusiness_IdAndCode(10L, "MAIN"))
                .thenReturn(false);
        when(storeRepository.saveAndFlush(any(Store.class)))
                .thenThrow(integrityFailure(
                        new SQLException(
                                "Unique index or primary key violation: "
                                        + "\"PUBLIC.UQ_STORES_BUSINESS_CODE_INDEX_5 "
                                        + "ON PUBLIC.STORES(BUSINESS_ID, CODE)\"",
                                "23505"
                        )
                ));

        assertThatThrownBy(() -> storeService.create(
                createRequest("Main Store", "MAIN")
        ))
                .isInstanceOf(DuplicateStoreCodeException.class)
                .hasMessage(
                        "Store code already exists in this business: MAIN"
                );
    }

    @Test
    void translatesStoreCodeConstraintViolationWhenSqlStateIsUnavailable() {

        stubOwnerAndBusiness();
        when(storeRepository.existsByBusiness_IdAndCode(10L, "MAIN"))
                .thenReturn(false);
        when(storeRepository.saveAndFlush(any(Store.class)))
                .thenThrow(integrityFailure(
                        new ConstraintViolationException(
                                "could not execute statement",
                                new SQLException(
                                        "duplicate key value violates unique "
                                                + "constraint",
                                        (String) null
                                ),
                                "uq_stores_business_code"
                        )
                ));

        assertThatThrownBy(() -> storeService.create(
                createRequest("Main Store", "MAIN")
        ))
                .isInstanceOf(DuplicateStoreCodeException.class)
                .hasMessage(
                        "Store code already exists in this business: MAIN"
                );
    }

    @Test
    void rethrowsStoreCodeConstraintViolationWithNonUniqueSqlState() {

        stubOwnerAndBusiness();
        when(storeRepository.existsByBusiness_IdAndCode(10L, "MAIN"))
                .thenReturn(false);

        DataIntegrityViolationException failure = integrityFailure(
                new ConstraintViolationException(
                        "could not execute statement",
                        new SQLException(
                                "check constraint violated",
                                "23514"
                        ),
                        "uq_stores_business_code"
                )
        );
        when(storeRepository.saveAndFlush(any(Store.class)))
                .thenThrow(failure);

        assertThatThrownBy(() -> storeService.create(
                createRequest("Main Store", "MAIN")
        )).isSameAs(failure);
    }

    @Test
    void rethrowsUnrelatedHibernateConstraintViolationUnchanged() {

        stubOwnerAndBusiness();
        when(storeRepository.existsByBusiness_IdAndCode(10L, "MAIN"))
                .thenReturn(false);

        DataIntegrityViolationException failure = integrityFailure(
                new ConstraintViolationException(
                        "could not execute statement",
                        new SQLException(
                                "check constraint violated",
                                "23514"
                        ),
                        "chk_store_name_not_blank"
                )
        );
        when(storeRepository.saveAndFlush(any(Store.class)))
                .thenThrow(failure);

        assertThatThrownBy(() -> storeService.create(
                createRequest("Main Store", "MAIN")
        )).isSameAs(failure);
    }

    @Test
    void rethrowsValueTooLongIntegrityViolationUnchanged() {

        stubOwnerAndBusiness();
        when(storeRepository.existsByBusiness_IdAndCode(10L, "MAIN"))
                .thenReturn(false);

        DataIntegrityViolationException failure = integrityFailure(
                new SQLException(
                        "Value too long for column \"CODE\"",
                        "22001"
                )
        );
        when(storeRepository.saveAndFlush(any(Store.class)))
                .thenThrow(failure);

        assertThatThrownBy(() -> storeService.create(
                createRequest("Main Store", "MAIN")
        )).isSameAs(failure);
    }

    @Test
    void rethrowsUniqueViolationOnAnotherConstraintUnchanged() {

        stubOwnerAndBusiness();
        when(storeRepository.existsByBusiness_IdAndCode(10L, "MAIN"))
                .thenReturn(false);

        DataIntegrityViolationException failure = integrityFailure(
                new SQLException(
                        "Unique index violation: uk_stores_other",
                        "23505"
                )
        );
        when(storeRepository.saveAndFlush(any(Store.class)))
                .thenThrow(failure);

        assertThatThrownBy(() -> storeService.create(
                createRequest("Main Store", "MAIN")
        )).isSameAs(failure);
    }

    @Test
    void rejectsCodeThatExceedsLimitAfterUppercasingBeforePersistence() {

        stubOwnerAndBusiness();

        assertThatThrownBy(() -> storeService.create(
                createRequest("Umlaut Store", "\u00df".repeat(50))
        ))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Store code must be at most 50 characters");

        verifyNoInteractions(storeRepository);
    }

    private void stubOwnerAndBusiness() {

        User owner = mock(User.class);
        Business business = mock(Business.class);

        when(owner.getId()).thenReturn(1L);
        when(userRepository.findByUsername("owner"))
                .thenReturn(Optional.of(owner));
        lenient().when(business.getId()).thenReturn(10L);
        when(businessRepository.findFirstByOwner_IdOrderByIdAsc(1L))
                .thenReturn(Optional.of(business));
    }

    private CreateStoreRequest createRequest(String name, String code) {

        CreateStoreRequest request = new CreateStoreRequest();
        request.setName(name);
        request.setCode(code);
        return request;
    }

    private DataIntegrityViolationException integrityFailure(Throwable cause) {

        return new DataIntegrityViolationException(
                "could not execute statement",
                cause
        );
    }
}
