package com.adrdevp.ledgerflow.account;

import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface AccountRepository extends JpaRepository<Account, UUID> {

    List<Account> findAllByUserIdOrderByCreatedAtDesc(UUID userId);

    List<Account> findAllByUserEmailNotOrderByCreatedAtDesc(String systemEmail);

    Optional<Account> findByAccountNumber(String accountNumber);

    boolean existsByAccountNumber(String accountNumber);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from Account a join fetch a.user where a.id = :id")
    Optional<Account> findByIdForUpdate(@Param("id") UUID id);

    @Query("select a.currency, count(a) from Account a where a.status = :status and a.user.email <> :systemEmail group by a.currency")
    List<Object[]> countCustomerAccountsByCurrencyAndStatus(
            @Param("status") AccountStatus status,
            @Param("systemEmail") String systemEmail
    );
}
