package io.github.erkutoguz.ledgercore.ledger;


import io.github.erkutoguz.ledgercore.common.exception.InvalidArgumentException;
import jakarta.persistence.*;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "postings")
public class Posting {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "journal_entry_id", nullable = false, updatable = false)
    private UUID journalEntryId;

    @Column(name = "account_id", nullable = false, updatable = false)
    private UUID accountId;

    @Column(name = "direction", nullable = false, updatable = false)
    @Enumerated(EnumType.STRING)
    private PostingDirection direction;

    @Column(name = "amount", nullable = false, updatable = false)
    private long amount;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected Posting() {}

    private Posting(UUID journalEntryId, UUID accountId, PostingDirection direction, long amount, Instant now) {
        this.journalEntryId = journalEntryId;
        this.accountId = accountId;
        this.direction = direction;
        this.amount = amount;
        this.createdAt = now;
    }

    public static Posting create(UUID journalEntryId, UUID accountId, PostingDirection direction, long amount) {
        if(journalEntryId == null) {
            throw new InvalidArgumentException("Journal Entry Id cannot be null");
        }
        if(accountId == null) {
            throw new InvalidArgumentException("Account Id cannot be null");
        }
        if(direction == null) {
            throw new InvalidArgumentException("Posting Direction cannot be null");
        }
        if(amount <= 0) {
            throw new InvalidArgumentException("Amount must be greater than 0");
        }
        Instant now = Instant.now();
        return new Posting(journalEntryId, accountId, direction, amount, now);
    }

    public UUID getId() {
        return id;
    }

    public UUID getJournalEntryId() {
        return journalEntryId;
    }

    public UUID getAccountId() {
        return accountId;
    }

    public PostingDirection getDirection() {
        return direction;
    }

    public long getAmount() {
        return amount;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
