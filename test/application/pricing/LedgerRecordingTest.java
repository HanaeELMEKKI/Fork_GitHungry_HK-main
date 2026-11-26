package application.pricing;

import domain.common.StateTransition;
import domain.order.Order;
import domain.order.OrderLine;
import domain.order.OrderState;
import domain.pricing.BillingRecord;
import domain.pricing.Fare;
import domain.pricing.FareCalculator;
import domain.pricing.LedgerEntry;
import domain.pricing.PricingConfig;
import technicalservices.persistence.InMemoryBillingRepository;
import technicalservices.persistence.InMemoryOrderRepository;

import java.time.Instant;
import java.util.List;

// Each delivered order gets one numbered ledger entry with its final state, its state change times and its charge.
// Run from the repository root: python3 test/run_tests.py
public final class LedgerRecordingTest {

    private static final FareCalculator FARES = FareCalculator.from(new PricingConfig(399, 200, 1500, 250));

    private final InMemoryOrderRepository orders = new InMemoryOrderRepository();
    private final InMemoryBillingRepository billing = new InMemoryBillingRepository();
    private final FinalizeDeliveredOrder finalize = new FinalizeDeliveredOrder(orders, billing,
            order -> FARES.price(order.lines()));

    private LedgerRecordingTest() {}

    public static void main(String[] args) {
        new LedgerRecordingTest().checkEntryContents();
        new LedgerRecordingTest().checkNumbering();
        checkRules();
        System.out.println("LedgerRecordingTest passed");
    }

    private void checkEntryContents() {
        Order order = deliver(1);
        BillingRecord record = finalize.finalizeOrder(1).record();
        LedgerEntry entry = record.ledgerEntry();
        check(entry.entryId() == 1 && entry.orderId() == 1, "the first entry is L-1 for order 1");
        check(entry.orderState() == OrderState.DELIVERED, "the entry keeps the order's final state");
        check(entry.stateTimes().equals(order.history()) && entry.stateTimes().size() == 6,
                "the entry keeps every state change from placed to delivered");
        Instant placed = entry.timeOf(OrderState.PLACED);
        Instant delivered = entry.timeOf(OrderState.DELIVERED);
        check(placed != null && delivered != null && !placed.isAfter(delivered), "placed comes before delivered");
        check(!entry.recordedAt().isBefore(delivered), "the entry is recorded after delivery");
        check(entry.timeOf(OrderState.REJECTED) == null, "a state the order never had has no time");
        // 2 x $4.99 = $9.98, under the $15.00 threshold: + $3.99 + $2.00 + $2.50 = $18.47
        check(entry.fare().subtotalCents() == 998 && entry.feesCents() == 849 && entry.totalCents() == 1847,
                "the entry keeps the subtotal, fees and total");
        check(entry.fare().equals(record.summary().fare()), "the ledger and the summary show the same charges");
    }

    private void checkNumbering() {
        deliver(1);
        deliver(2);
        deliver(3);
        check(finalize.finalizeOrder(1).record().ledgerEntry().entryId() == 1, "order 1 gets L-1");
        check(!finalize.finalizeOrder(1).created(), "a retry does not write a second entry");
        check(finalize.finalizeOrder(3).record().ledgerEntry().entryId() == 2, "a retry does not use up a number");
        check(finalize.finalizeOrder(2).record().ledgerEntry().entryId() == 3, "entries are numbered as written");
        billing.clear();
        check(billing.nextLedgerEntryId() == 1, "the simulator reset starts the ledger at L-1 again");
    }

    private static void checkRules() {
        Fare fare = FARES.price(List.of(new OrderLine("Fries", 1, 499)));
        List<StateTransition> times = List.of(StateTransition.create(null, "PLACED"));
        refused(() -> new LedgerEntry(1, 1, OrderState.READY, times, fare, Instant.now()),
                "an order that is not delivered cannot be charged");
        refused(() -> new LedgerEntry(0, 1, OrderState.DELIVERED, times, fare, Instant.now()),
                "an entry needs a positive number");
        refused(() -> new LedgerEntry(1, 1, OrderState.DELIVERED, times, fare, null), "an entry needs a time");
    }

    // Saves the order as placed, then moves it through each state so its history has a time for each
    private Order deliver(long id) {
        Order order = new Order(id, "alice@example.com", "Boustan", List.of(new OrderLine("Fries", 2, 499)),
                OrderState.PLACED, "", List.of(StateTransition.create(null, "PLACED")));
        orders.save(order);
        for (OrderState next : List.of(OrderState.ACCEPTED, OrderState.PREPARING, OrderState.READY,
                OrderState.PICKED_UP, OrderState.DELIVERED)) {
            Order current = orders.findById(id);
            check(orders.replace(current, current.transitionTo(next).order()), "order moves to " + next);
        }
        return orders.findById(id);
    }

    private static void refused(Runnable action, String message) {
        try {
            action.run();
        } catch (IllegalArgumentException | NullPointerException expected) {
            return;
        }
        throw new AssertionError(message);
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
