package com.creator.RetailFlow.exception;

import org.hibernate.exception.ConstraintViolationException;

public class DatabaseConstraintException extends RuntimeException {
    public DatabaseConstraintException(String message) {

    }

    private static final String STORE_CODE_CONSTRAINT = "uq_stores_business_code";

    public static boolean isStoreCodeUniqueConstraintViolation(Throwable ex){
        Throwable cur = ex;
        while(cur != null){
            if(cur instanceof ConstraintViolationException){
                ConstraintViolationException constraintViolationException = (ConstraintViolationException) cur;
                String constraintName = constraintViolationException.getConstraintName();
                String sqlState = constraintViolationException.getSQLState();
                return STORE_CODE_CONSTRAINT.equalsIgnoreCase(
                        constraintName == null ? "" : constraintName.trim()
                ) && "23505".equals(sqlState);
            }
            cur = cur.getCause();
        }
        return false;
    }
}
