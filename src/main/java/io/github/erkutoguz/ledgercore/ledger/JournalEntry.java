package io.github.erkutoguz.ledgercore.ledger;

import io.github.erkutoguz.ledgercore.common.exception.InvalidArgumentException;
import io.github.erkutoguz.ledgercore.common.exception.InvalidStateException;
import jakarta.persistence.*;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "journal_entries")
public class JournalEntry {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "entry_type", nullable = false, updatable = false)
    @Enumerated(EnumType.STRING)
    private JournalEntryType entryType;

    @Column(name = "reference_id", updatable = false)
    private UUID referenceId;

    @Column(name = "currency", nullable = false, length = 3, updatable = false)
    private String currency;

    @Column(name = "description", length = 128, updatable = false)
    private String description;

    @Column(name = "initiated_by", updatable = false)
    private UUID initiatedBy;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected JournalEntry() {}

    private JournalEntry(JournalEntryType entryType, UUID referenceId, String currency, String description, UUID initiatedBy, Instant now){
        this.entryType = entryType;
        this.referenceId = referenceId;
        this.currency = currency;
        this.description = description;
        this.initiatedBy = initiatedBy;
        this.createdAt = now;
    }

    public static JournalEntry create(JournalEntryType entryType, UUID referenceId, String currency, String description, UUID initiatedBy) {
        if(entryType == null) {
            throw new InvalidStateException("Journal entry type cannot be null");
        }

        if(currency == null || !currency.matches("^[A-Z]{3}$")) {
            throw new InvalidArgumentException("Currency must be 3 char length");
        }

        if(
                (entryType == JournalEntryType.REVERSAL && referenceId == null) ||
                (entryType != JournalEntryType.REVERSAL && referenceId != null)
        ) {
            throw new InvalidArgumentException("REVERSAL entries require a referenceId, while other entry types must not have one");
        }

        if(description != null && description.length() > 128) {
            throw new InvalidArgumentException("Description must be at most 128 characters");
        }

        Instant now = Instant.now();
        return new JournalEntry(entryType, referenceId, currency, description, initiatedBy, now);
    }

    public UUID getId() {
        return id;
    }

    public JournalEntryType getEntryType() {
        return entryType;
    }

    public UUID getReferenceId() {
        return referenceId;
    }

    public String getCurrency() {
        return currency;
    }

    public String getDescription() {
        return description;
    }

    public UUID getInitiatedBy() {
        return initiatedBy;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
