package technicalservices.persistence;

import domain.pricing.BillingRecord;
import domain.pricing.RefundLedgerEntry;

import java.util.List;

// Persistence boundary for PRC's completed summaries and their matching ledger entries.
public interface BillingRepository {
    BillingRecord findByOrderId(long orderId);
    // Returns false for an already billed order; rejects an entry ID used by another saved entry.
    boolean saveIfAbsent(BillingRecord record);
    List<BillingRecord> findAll();

    RefundLedgerEntry findRefundByOrderId(long orderId);
    // Requires a stored charge. Returns false for an already refunded order; rejects reused entry IDs.
    // Authorization, lifecycle checks and the refund amount are the application's responsibility.
    boolean saveRefundIfAbsent(RefundLedgerEntry refund);
    List<RefundLedgerEntry> findAllRefunds();

    // Charges and refunds share numbering; manual saved IDs advance the next number past them.
    long nextLedgerEntryId();

    // Removes charges, refunds and numbering state, used by the simulator reset
    void clear();
}
