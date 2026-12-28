package com.adrdevp.ledgerflow.transaction;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface TransactionRepository extends JpaRepository<Transaction, UUID>, JpaSpecificationExecutor<Transaction> {

    @Query("select t.sourceCurrency, sum(t.sourceAmount) from Transaction t "
            + "where t.status = :status and t.createdAt >= :since group by t.sourceCurrency")
    List<Object[]> sumSourceVolumeByCurrencySince(
            @Param("status") TransactionStatus status,
            @Param("since") Instant since
    );

    long countByCreatedAtGreaterThanEqual(Instant since);
}
