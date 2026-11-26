package technicalservices.persistence;

import domain.pricing.BillingRecord;
import domain.pricing.RefundLedgerEntry;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

// The atomic insert is the duplicate-billing safeguard for the in-memory technical service.
public final class InMemoryBillingRepository implements BillingRepository {
    private final Map<Long, BillingRecord> records = new LinkedHashMap<>();
    private final Map<Long, RefundLedgerEntry> refunds = new LinkedHashMap<>();
    private final Set<Long> ledgerEntryIds = new HashSet<>();
    private long nextLedgerEntryId = 1;

    @Override public synchronized BillingRecord findByOrderId(long orderId) { return records.get(orderId); }
    @Override public synchronized boolean saveIfAbsent(BillingRecord record) {
        Objects.requireNonNull(record, "record");
        if (records.containsKey(record.summary().orderId())) return false;
        requireUnusedEntryId(record.ledgerEntry().entryId());
        records.put(record.summary().orderId(), record);
        recordEntryId(record.ledgerEntry().entryId());
        return true;
    }
    @Override public synchronized List<BillingRecord> findAll() { return List.copyOf(records.values()); }
    @Override public synchronized RefundLedgerEntry findRefundByOrderId(long orderId) { return refunds.get(orderId); }
    @Override public synchronized boolean saveRefundIfAbsent(RefundLedgerEntry refund) {
        Objects.requireNonNull(refund, "refund");
        if (refunds.containsKey(refund.orderId())) return false;
        if (!records.containsKey(refund.orderId())) {
            throw new IllegalArgumentException("A refund requires a stored charge for the order.");
        }
        requireUnusedEntryId(refund.entryId());
        refunds.put(refund.orderId(), refund);
        recordEntryId(refund.entryId());
        return true;
    }
    @Override public synchronized List<RefundLedgerEntry> findAllRefunds() { return List.copyOf(refunds.values()); }
    @Override public synchronized long nextLedgerEntryId() {
        if (nextLedgerEntryId == 0) throw new IllegalStateException("Ledger entry IDs are exhausted.");
        long id = nextLedgerEntryId;
        nextLedgerEntryId = id == Long.MAX_VALUE ? 0 : id + 1;
        return id;
    }
    private void requireUnusedEntryId(long id) {
        if (ledgerEntryIds.contains(id)) throw new IllegalArgumentException("Ledger entry ID is already stored.");
    }
    private void recordEntryId(long id) {
        ledgerEntryIds.add(id);
        // Zero means the positive long ID range is exhausted; never wrap into negative IDs.
        if (nextLedgerEntryId != 0 && id >= nextLedgerEntryId) {
            nextLedgerEntryId = id == Long.MAX_VALUE ? 0 : id + 1;
        }
    }
    @Override public synchronized void clear() {
        records.clear();
        refunds.clear();
        ledgerEntryIds.clear();
        nextLedgerEntryId = 1;
    }
}
