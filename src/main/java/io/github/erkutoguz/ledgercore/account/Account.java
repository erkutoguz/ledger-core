package io.github.erkutoguz.ledgercore.account;

import io.github.erkutoguz.ledgercore.common.exception.InsufficientBalanceException;
import io.github.erkutoguz.ledgercore.common.exception.InvalidArgumentException;
import io.github.erkutoguz.ledgercore.common.exception.InvalidStateException;
import jakarta.persistence.*;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "accounts")
public class Account {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "user_id")
    private UUID userId;

    @Column(name = "account_type", nullable = false)
    @Enumerated(EnumType.STRING)
    private AccountType accountType;

    @Column(name = "currency", length = 3, nullable = false)
    private String currency;

    @Column(name = "balance", nullable = false)
    private long balance;

    @Column(name = "allow_negative", nullable = false)
    private boolean allowNegative;

    @Column(name = "status", nullable = false)
    @Enumerated(EnumType.STRING)
    private AccountStatus status;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected Account() {}

    private Account(UUID userId, String currency, Instant now) {
        this.userId = userId;
        this.accountType = AccountType.USER_WALLET;
        this.currency = currency;
        this.balance = 0L;
        this.allowNegative = false;
        this.status = AccountStatus.ACTIVE;
        this.createdAt = now;
        this.updatedAt = now;
    }

    public static Account create(UUID userId, String currency) {
        if(userId == null) {
            throw new InvalidArgumentException("User Id cannot be null");
        }
        if(currency == null || !currency.matches("^[A-Z]{3}$")) {
            throw new InvalidArgumentException("Currency must be 3 char length");
        }

        Instant now = Instant.now();
        return new Account(userId, currency, now);
    }

    public void markAccountFrozen(){
        if(this.status != AccountStatus.ACTIVE) {
            throw new InvalidStateException("Account must be active");
        }
        this.status = AccountStatus.FROZEN;
        updateTime();
    }

    public void markAccountClosed(){
        if(this.status == AccountStatus.CLOSED) {
            throw new InvalidStateException("Closed accounts cannot be close again");
        }
        if (this.balance != 0) {
            throw new InvalidStateException("Balance should be 0 to close account");
        }
        this.status = AccountStatus.CLOSED;
        updateTime();
    }

    public void markAccountActive(){
        if(this.status == AccountStatus.CLOSED) {
            throw new InvalidStateException("Closed account cannot be activated");
        }
        this.status = AccountStatus.ACTIVE;
        updateTime();
    }

    public void credit(long amount) {
        checkActiveness();
        requirePositiveAmount(amount);
        this.balance = Math.addExact(this.balance, amount);
        updateTime();
    }

    public void debit(long amount) {
        checkActiveness();
        requirePositiveAmount(amount);
        if (!this.allowNegative && this.balance < amount) {
            throw new InsufficientBalanceException("Insufficient balance for account " + this.id);
        }
        this.balance = Math.subtractExact(this.balance, amount);
        updateTime();
    }

    private void checkActiveness() {
        if (this.status != AccountStatus.ACTIVE) {
            throw new InvalidStateException("Account must be active");
        }
    }

    private void requirePositiveAmount(long amount) {
        if (amount <= 0) {
            throw new InvalidArgumentException("Amount must be greater than 0");
        }
    }

    private void updateTime(){
        this.updatedAt = Instant.now();
    }

    public UUID getId() {
        return id;
    }

    public UUID getUserId() {
        return userId;
    }

    public AccountType getAccountType() {
        return accountType;
    }

    public String getCurrency() {
        return currency;
    }

    public long getBalance() {
        return balance;
    }

    public boolean isAllowNegative() {
        return allowNegative;
    }

    public AccountStatus getStatus() {
        return status;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
