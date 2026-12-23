package io.github.erkutoguz.ledgercore.account;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface AccountRepository extends JpaRepository<Account, UUID> {
    List<Account> findAllByUserId(UUID userId);
    Optional<Account> findByIdAndUserId(UUID id, UUID userId);
    Optional<Account> findByAccountTypeAndCurrency(AccountType accountType, String currency);
    boolean existsByUserIdAndCurrencyAndAccountType(UUID userId, String currency, AccountType accountType);

    @Query(value = """
    SELECT *
    FROM accounts
    WHERE id = :id
    FOR UPDATE
    """, nativeQuery = true)
    Optional<Account> findByIdForUpdate(@Param("id") UUID id);

    @Query(value = """
    SELECT *
    FROM accounts
    WHERE id IN (:ids)
    ORDER BY id ASC
    FOR UPDATE
    """, nativeQuery = true)
    List<Account> findAllByIdInForUpdate(@Param("ids") Collection<UUID> ids);

    @Query("SELECT a.currency FROM Account a WHERE a.id = :id AND a.userId = :userId")
    Optional<String> findCurrencyByIdAndUserId(@Param("id") UUID id, @Param("userId") UUID userId);

    @Query("SELECT a.id FROM Account a WHERE a.accountType = :accountType AND a.currency = :currency")
    Optional<UUID> findIdByAccountTypeAndCurrency(
            @Param("accountType") AccountType accountType,
            @Param("currency") String currency
    );
}
