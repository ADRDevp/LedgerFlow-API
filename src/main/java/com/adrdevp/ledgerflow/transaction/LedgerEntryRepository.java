package com.adrdevp.ledgerflow.transaction;

import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

public interface LedgerEntryRepository extends JpaRepository<LedgerEntry, UUID>, JpaSpecificationExecutor<LedgerEntry> {

    List<LedgerEntry> findAllByTransactionIdOrderByCreatedAtAscIdAsc(UUID transactionId);

    List<LedgerEntry> findAllByTransactionIdInOrderByCreatedAtAscIdAsc(Collection<UUID> transactionIds);
}
