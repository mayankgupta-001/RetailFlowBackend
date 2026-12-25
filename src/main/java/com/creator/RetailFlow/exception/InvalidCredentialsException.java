package com.creator.RetailFlow.exception;

/**
 * Login failed because the username or password was wrong. The message is
 * deliberately generic so the response never reveals which one was wrong.
 */
public class InvalidCredentialsException extends RuntimeException {

    public InvalidCredentialsException() {
        super("Invalid username or password");
    }
}
