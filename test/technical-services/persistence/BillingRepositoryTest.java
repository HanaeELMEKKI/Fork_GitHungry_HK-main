package technicalservices.persistence;

import domain.common.StateTransition;
import domain.order.OrderLine;
import domain.order.OrderState;
import domain.pricing.BillingRecord;
import domain.pricing.Charge;
import domain.pricing.ChargeType;
import domain.pricing.Fare;
import domain.pricing.LedgerEntry;
import domain.pricing.OrderSummary;
import domain.pricing.RefundLedgerEntry;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

// Run from the repository root: python test/run_tests.py
public final class BillingRepositoryTest {
    private static final Instant RECORDED_AT = Instant.parse("2026-11-10T12:00:00Z");
    private static final Fare FARE = new Fare(1000,
            List.of(new Charge(ChargeType.DELIVERY_FEE, 101), new Charge(ChargeType.SERVICE_FEE, 202)), 1303);
    private static final List<StateTransition> HISTORY = List.of(
            new StateTransition(UUID.fromString("00000000-0000-0000-0000-000000000001"),
                    RECORDED_AT.minusSeconds(600), null, "PLACED"),
            new StateTransition(UUID.fromString("00000000-0000-0000-0000-000000000002"),
                    RECORDED_AT.minusSeconds(1), "READY", "DELIVERED"));

    private BillingRepositoryTest() {}

    public static void main(String[] args) {
        storesChargesWithoutChangingTheirContents();
        keepsLedgerIdsUniqueAcrossChargesAndRefunds();
        storesRefundsSeparately();
        rejectsInvalidRefundsWithoutChangingStorage();
        handlesTheLastPositiveLedgerId();
        clearsAllStorageAndCanBeReused();
        sharedDatabaseResetClearsBilling();
        System.out.println("BillingRepositoryTest passed");
    }

    private static void storesChargesWithoutChangingTheirContents() {
        BillingRepository repository = new InMemoryBillingRepository();
        List<StateTransition> history = new ArrayList<>(HISTORY);
        BillingRecord first = new BillingRecord(summary(3),
                new LedgerEntry(7, 3, OrderState.DELIVERED, history, FARE, RECORDED_AT));
        BillingRecord second = charge(1, 2);
        check(repository.saveIfAbsent(first), "first charge is saved");
        history.clear();
        List<BillingRecord> snapshot = repository.findAll();
        expect(UnsupportedOperationException.class, snapshot::clear);
        check(repository.saveIfAbsent(second), "a different order can be charged");
        check(repository.findByOrderId(3).equals(first), "lookup returns the stored charge");
        check(repository.findByOrderId(999) == null, "unknown order has no charge");
        check(repository.findAll().equals(List.of(first, second)), "charges retain insertion order");
        check(first.summary().equals(summary(3)) && first.summary().fare().equals(FARE)
                && first.ledgerEntry().fare().equals(FARE), "summary, order lines and exact calculated fare are preserved");
        LedgerEntry entry = repository.findByOrderId(3).ledgerEntry();
        check(entry.orderState() == OrderState.DELIVERED && entry.stateTimes().equals(HISTORY),
                "original state and transition history are preserved");
        check(entry.recordedAt().equals(RECORDED_AT)
                && entry.timeOf(OrderState.PLACED).equals(RECORDED_AT.minusSeconds(600))
                && entry.timeOf(OrderState.DELIVERED).equals(RECORDED_AT.minusSeconds(1)), "all timestamps are preserved");
        expect(UnsupportedOperationException.class, entry.stateTimes()::clear);
        expect(UnsupportedOperationException.class, first.summary().lines()::clear);
        expect(UnsupportedOperationException.class, first.summary().fare().charges()::clear);
        check(!repository.saveIfAbsent(first) && !repository.saveIfAbsent(charge(3, 900)),
                "both identical and different charge attempts for the same order return false");
        expect(NullPointerException.class, () -> repository.saveIfAbsent(null));
        check(repository.findAll().equals(List.of(first, second)), "duplicate and invalid saves preserve original records");
        check(snapshot.equals(List.of(first)), "charge reads are independent immutable snapshots");
        check(repository.nextLedgerEntryId() == 8, "duplicate attempts do not advance numbering");
    }

    private static void keepsLedgerIdsUniqueAcrossChargesAndRefunds() {
        BillingRepository repository = new InMemoryBillingRepository();
        check(repository.nextLedgerEntryId() == 1 && repository.nextLedgerEntryId() == 2, "IDs start at one and advance");
        BillingRecord first = charge(1, 2);
        check(repository.saveIfAbsent(first), "an allocated ID can be saved");
        expect(IllegalArgumentException.class, () -> repository.saveIfAbsent(charge(2, 2)));
        check(repository.findByOrderId(2) == null && repository.findAll().equals(List.of(first)),
                "conflicting charge ID cannot insert or overwrite an order");
        check(repository.nextLedgerEntryId() == 3, "ID conflict does not consume a number");
        BillingRecord second = charge(2, 40);
        check(repository.saveIfAbsent(second) && repository.nextLedgerEntryId() == 41,
                "manually supplied charge IDs advance the allocator");
        RefundLedgerEntry refund = new RefundLedgerEntry(41, 1, 300, RECORDED_AT.plusSeconds(10));
        check(repository.saveRefundIfAbsent(refund), "refund uses the shared numbering");
        expect(IllegalArgumentException.class, () -> repository.saveIfAbsent(charge(3, 41)));
        expect(IllegalArgumentException.class,
                () -> repository.saveRefundIfAbsent(new RefundLedgerEntry(41, 2, 100, RECORDED_AT)));
        expect(IllegalArgumentException.class,
                () -> repository.saveRefundIfAbsent(new RefundLedgerEntry(40, 2, 100, RECORDED_AT)));
        check(repository.findAll().equals(List.of(first, second)) && repository.findAllRefunds().equals(List.of(refund)),
                "all cross-type ID conflicts leave stored data unchanged");
        check(repository.nextLedgerEntryId() == 42, "rejected charge and refund conflicts leave numbering unchanged");
        check(repository.saveRefundIfAbsent(new RefundLedgerEntry(100, 2, 100, RECORDED_AT)), "manual refund ID is saved");
        check(repository.nextLedgerEntryId() == 101, "manual refund IDs also advance the allocator");
        check(repository.findByOrderId(1).ledgerEntry().entryId() == 2
                && repository.findByOrderId(2).ledgerEntry().entryId() == 40, "original charge IDs remain unchanged");
    }

    private static void storesRefundsSeparately() {
        BillingRepository repository = new InMemoryBillingRepository();
        BillingRecord first = charge(1, 1);
        BillingRecord second = charge(2, 2);
        repository.saveIfAbsent(first);
        repository.saveIfAbsent(second);
        RefundLedgerEntry secondRefund = new RefundLedgerEntry(3, 2, 200, RECORDED_AT.plusSeconds(20));
        RefundLedgerEntry firstRefund = new RefundLedgerEntry(4, 1, 1303, RECORDED_AT.plusSeconds(30));
        check(repository.saveRefundIfAbsent(secondRefund), "refund is saved against its original charge");
        List<RefundLedgerEntry> snapshot = repository.findAllRefunds();
        expect(UnsupportedOperationException.class, snapshot::clear);
        check(repository.saveRefundIfAbsent(firstRefund), "different orders have separate refunds");
        check(repository.findRefundByOrderId(1).equals(firstRefund)
                && repository.findRefundByOrderId(2).equals(secondRefund), "refund lookup preserves all fields");
        check(repository.findRefundByOrderId(999) == null, "unknown order has no refund");
        check(repository.findAllRefunds().equals(List.of(secondRefund, firstRefund)), "refunds retain insertion order");
        check(firstRefund.amountCents() == 1303 && firstRefund.recordedAt().equals(RECORDED_AT.plusSeconds(30)),
                "positive refunded amount and exact timestamp are preserved");
        check(!repository.saveRefundIfAbsent(firstRefund)
                && !repository.saveRefundIfAbsent(new RefundLedgerEntry(90, 1, 500, RECORDED_AT)),
                "repeated or conflicting refunds for an already refunded order return false");
        expect(NullPointerException.class, () -> repository.saveRefundIfAbsent(null));
        check(repository.findRefundByOrderId(1).equals(firstRefund) && repository.findRefundByOrderId(2).equals(secondRefund),
                "duplicate and null refund attempts preserve all original refunds");
        check(repository.findAll().equals(List.of(first, second)) && repository.findByOrderId(1).summary().equals(first.summary()),
                "refunds never overwrite charges or summaries, and charge queries keep their original type");
        check(snapshot.equals(List.of(secondRefund)), "refund snapshots do not change after later saves");
        check(repository.nextLedgerEntryId() == 5, "duplicate refund attempts do not advance numbering");
    }

    private static void rejectsInvalidRefundsWithoutChangingStorage() {
        BillingRepository repository = new InMemoryBillingRepository();
        expect(NullPointerException.class, () -> repository.saveIfAbsent(null));
        expect(NullPointerException.class, () -> repository.saveRefundIfAbsent(null));
        for (long invalid : new long[] {0, -1}) {
            expect(IllegalArgumentException.class, () -> new RefundLedgerEntry(invalid, 1, 1, RECORDED_AT));
            expect(IllegalArgumentException.class, () -> new RefundLedgerEntry(1, invalid, 1, RECORDED_AT));
            expect(IllegalArgumentException.class, () -> new RefundLedgerEntry(1, 1, invalid, RECORDED_AT));
        }
        expect(NullPointerException.class, () -> new RefundLedgerEntry(1, 1, 1, null));
        expect(IllegalArgumentException.class,
                () -> repository.saveRefundIfAbsent(new RefundLedgerEntry(50, 99, 100, RECORDED_AT)));
        check(repository.findAll().isEmpty() && repository.findAllRefunds().isEmpty(), "invalid operations leave empty storage intact");
        check(repository.nextLedgerEntryId() == 1, "orphan refund does not advance numbering");
        BillingRecord charge = charge(1, 2);
        repository.saveIfAbsent(charge);
        expect(IllegalArgumentException.class,
                () -> repository.saveRefundIfAbsent(new RefundLedgerEntry(50, 99, 100, RECORDED_AT)));
        check(repository.findAll().equals(List.of(charge)) && repository.findAllRefunds().isEmpty(),
                "orphan refund does not change existing charges");
        check(repository.saveRefundIfAbsent(new RefundLedgerEntry(50, 1, 100, RECORDED_AT)),
                "rejected orphan refund did not reserve its ID");
    }

    private static void handlesTheLastPositiveLedgerId() {
        BillingRepository repository = new InMemoryBillingRepository();
        repository.saveIfAbsent(charge(1, Long.MAX_VALUE - 1));
        check(repository.nextLedgerEntryId() == Long.MAX_VALUE, "last positive ID is allocated without overflow");
        repository.saveRefundIfAbsent(new RefundLedgerEntry(Long.MAX_VALUE, 1, 1, RECORDED_AT));
        expect(IllegalStateException.class, repository::nextLedgerEntryId);
        check(repository.findRefundByOrderId(1).entryId() == Long.MAX_VALUE, "largest valid ID is preserved");
        repository.clear();
        repository.saveIfAbsent(charge(2, Long.MAX_VALUE));
        expect(IllegalStateException.class, repository::nextLedgerEntryId);
        check(repository.findByOrderId(2).ledgerEntry().entryId() == Long.MAX_VALUE,
                "manually saved maximum ID cannot wrap numbering into negatives");
    }

    private static void clearsAllStorageAndCanBeReused() {
        BillingRepository repository = new InMemoryBillingRepository();
        populate(repository);
        List<BillingRecord> charges = repository.findAll();
        List<RefundLedgerEntry> refunds = repository.findAllRefunds();
        repository.clear();
        checkEmpty(repository);
        check(charges.size() == 1 && refunds.size() == 1, "clear does not mutate previously returned snapshots");
        check(repository.nextLedgerEntryId() == 1, "clear resets numbering to one");
        populate(repository);
        check(repository.findAll().size() == 1 && repository.findAllRefunds().size() == 1,
                "same repository and saved IDs can be reused after clear");
        repository.clear();
        repository.clear();
        checkEmpty(repository);
        check(repository.nextLedgerEntryId() == 1, "repeated clear is safe");
    }

    // MainMethodTests gives this class its own Database class loader.
    private static void sharedDatabaseResetClearsBilling() {
        Database database = Database.getInstance();
        BillingRepository repository = database.billing();
        try {
            populate(repository);
            database.reset();
            check(database.billing() == repository, "reset retains the original shared billing repository");
            checkEmpty(repository);
            check(repository.nextLedgerEntryId() == 1, "database reset restarts ledger numbering");
            populate(repository);
            check(repository.findRefundByOrderId(1) != null, "shared repository remains usable after reset");
        } finally {
            database.reset();
        }
    }

    private static void populate(BillingRepository repository) {
        check(repository.saveIfAbsent(charge(1, 1)), "charge fixture is saved");
        check(repository.saveRefundIfAbsent(new RefundLedgerEntry(2, 1, 100, RECORDED_AT)), "refund fixture is saved");
    }

    private static void checkEmpty(BillingRepository repository) {
        check(repository.findAll().isEmpty() && repository.findByOrderId(1) == null, "all charge storage is cleared");
        check(repository.findAllRefunds().isEmpty() && repository.findRefundByOrderId(1) == null, "all refund storage is cleared");
    }

    private static BillingRecord charge(long orderId, long entryId) {
        return new BillingRecord(summary(orderId), new LedgerEntry(entryId, orderId, OrderState.DELIVERED, HISTORY, FARE, RECORDED_AT));
    }

    private static OrderSummary summary(long orderId) {
        return new OrderSummary(orderId, "test-customer", "Test Restaurant", List.of(new OrderLine("Soup", 2, 500)), FARE,
                HISTORY.getLast().occurredAt());
    }

    private static void expect(Class<? extends RuntimeException> type, Runnable action) {
        try {
            action.run();
        } catch (RuntimeException exception) {
            if (type.isInstance(exception)) return;
            throw new AssertionError("Expected " + type.getSimpleName() + ", got " + exception, exception);
        }
        throw new AssertionError("Expected " + type.getSimpleName());
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
