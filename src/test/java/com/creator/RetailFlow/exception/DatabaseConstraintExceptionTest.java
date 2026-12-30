package com.creator.RetailFlow.exception;

import org.hibernate.exception.ConstraintViolationException;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;

import java.sql.SQLException;

import static org.junit.jupiter.api.Assertions.*;

class DatabaseConstraintExceptionTest {

    private static final String STORE_CODE_CONSTRAINT = "uq_stores_business_code";

    @Test
    void shouldReturnTrueForMatchingUniqueConstraint() {

        DataIntegrityViolationException exception =
                createException(
                        STORE_CODE_CONSTRAINT,
                        "23505"
                );

        assertTrue(
                DatabaseConstraintException.isStoreCodeUniqueConstraintViolation(
                        exception
                )
        );
    }

    @Test
    void shouldReturnFalseForUnrelatedConstraint() {

        DataIntegrityViolationException exception =
                createException(
                        "stores_name_not_null",
                        "23502"
                );

        assertFalse(
                DatabaseConstraintException.isStoreCodeUniqueConstraintViolation(
                        exception
                )
        );
    }

    @Test
    void shouldReturnFalseForIncorrectSqlState() {

        DataIntegrityViolationException exception =
                createException(
                        STORE_CODE_CONSTRAINT,
                        "23502"
                );

        assertFalse(
                DatabaseConstraintException.isStoreCodeUniqueConstraintViolation(
                        exception
                )
        );
    }

    @Test
    void shouldReturnFalseForExceptionWithoutConstraintMetadata() {

        RuntimeException exception =
                new RuntimeException("Database error");

        assertFalse(
                DatabaseConstraintException.isStoreCodeUniqueConstraintViolation(
                        exception
                )
        );
    }

    private DataIntegrityViolationException createException(
            String constraintName,
            String sqlState
    ) {

        SQLException sqlException =
                new SQLException("Database constraint violation", sqlState);

        ConstraintViolationException hibernateException =
                new ConstraintViolationException(
                        "Constraint violation",
                        sqlException,
                        "INSERT INTO stores",
                        constraintName
                );

        return new DataIntegrityViolationException(
                "Database integrity violation",
                hibernateException
        );
    }
}