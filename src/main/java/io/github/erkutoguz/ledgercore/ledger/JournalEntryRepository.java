package io.github.erkutoguz.ledgercore.ledger;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

@Repository
public interface JournalEntryRepository extends JpaRepository<JournalEntry, UUID> {

    boolean existsByReferenceId(UUID referenceId);
    Optional<JournalEntry> findByReferenceId(UUID referenceId);
    Page<JournalEntry> findAllByInitiatedByOrderByCreatedAtDesc(UUID initiatedBy, Pageable pageable);
    Page<JournalEntry> findAllByEntryTypeOrderByCreatedAtDesc(JournalEntryType entryType, Pageable pageable);
}
