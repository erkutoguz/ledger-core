package io.github.erkutoguz.ledgercore.ledger;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Repository
public interface PostingRepository extends JpaRepository<Posting, UUID> {
    List<Posting> findAllByJournalEntryId(UUID journalEntryId);
    @Query(value = """
        SELECT *
        FROM postings
        WHERE account_id = :accountId
        ORDER BY created_at DESC, id DESC
        LIMIT :limit
        """, nativeQuery = true)
    List<Posting> findStatementFirstPage(
            @Param("accountId") UUID accountId,
            @Param("limit") int limit
    );

    @Query(value = """
        SELECT *
        FROM postings
        WHERE account_id = :accountId
          AND (created_at, id) < (:lastCreatedAt, :lastId)
        ORDER BY created_at DESC, id DESC
        LIMIT :limit
        """, nativeQuery = true)
    List<Posting> findStatementNextPage(
            @Param("accountId") UUID accountId,
            @Param("lastCreatedAt") Instant lastCreatedAt,
            @Param("lastId") UUID lastId,
            @Param("limit") int limit
    );

    @Query(value = """
        SELECT COALESCE(SUM(
            CASE
                WHEN direction = 'CREDIT' THEN amount
                WHEN direction = 'DEBIT' THEN -amount
            END
        ), 0)
        FROM postings
        WHERE account_id = :accountId
        """, nativeQuery = true)
    long calculateBalanceFromPostings(@Param("accountId") UUID accountId);


}
