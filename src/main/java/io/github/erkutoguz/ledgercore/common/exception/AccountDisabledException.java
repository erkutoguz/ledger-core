package io.github.erkutoguz.ledgercore.common.exception;

public class AccountDisabledException extends UnauthorizedException {
    public AccountDisabledException(String message) {
        super(message);
    }
}