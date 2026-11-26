package application.pricing;

import domain.common.StateTransition;
import domain.order.Order;
import domain.order.OrderLine;
import domain.order.OrderState;
import domain.pricing.BillingRecord;
import domain.pricing.FareCalculator;
import domain.pricing.LedgerEntry;
import domain.pricing.OrderSummary;
import domain.pricing.PricingConfig;
import technicalservices.persistence.InMemoryBillingRepository;
import technicalservices.persistence.InMemoryOrderRepository;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

// The summary made after delivery shows the order, its charges and when it was delivered, and agrees with the ledger.
// Run from the repository root: python3 test/run_tests.py
public final class OrderSummaryTest {

    private static final FareCalculator FARES = FareCalculator.from(new PricingConfig(399, 200, 1500, 250));
    private static final List<OrderLine> LINES = List.of(new OrderLine("Fries", 2, 499), new OrderLine("Soda", 1, 250));

    private final InMemoryOrderRepository orders = new InMemoryOrderRepository();
    private final InMemoryBillingRepository billing = new InMemoryBillingRepository();
    private final FinalizeDeliveredOrder finalize = new FinalizeDeliveredOrder(orders, billing,
            order -> FARES.price(order.lines()));

    private OrderSummaryTest() {}

    public static void main(String[] args) {
        OrderSummaryTest test = new OrderSummaryTest();
        test.checkSummaryAfterDelivery();
        test.checkNoSummaryBeforeDelivery();
        checkRules();
        System.out.println("OrderSummaryTest passed");
    }

    private void checkSummaryAfterDelivery() {
        save(1, OrderState.PLACED);
        moveTo(1, OrderState.ACCEPTED, OrderState.PREPARING, OrderState.READY,
                OrderState.PICKED_UP, OrderState.DELIVERED);
        Order order = orders.findById(1);
        OrderSummary summary = finalize.finalizeOrder(1).record().summary();
        check(summary.orderId() == 1 && summary.customerId().equals("alice@example.com")
                && summary.restaurantName().equals("Boustan") && summary.lines().equals(LINES),
                "the summary shows the order, its customer, restaurant and items");
        // $9.98 + $2.50 = $12.48, under $15.00: + $3.99 + $2.00 + $2.50 = $20.97
        check(summary.fare().subtotalCents() == 1248 && summary.fare().totalCents() == 2097,
                "the summary uses the configured prices");
        Instant delivered = order.history().get(order.history().size() - 1).occurredAt();
        check(summary.deliveredAt().equals(delivered), "the summary shows when the order was delivered");
        check(summary.fare().equals(billing.findByOrderId(1).ledgerEntry().fare()), "the summary matches the ledger");
        check(finalize.finalizeOrder(1).record().summary().equals(summary), "asking again gives the same summary");
    }

    private void checkNoSummaryBeforeDelivery() {
        save(2, OrderState.PLACED);
        moveTo(2, OrderState.ACCEPTED, OrderState.PREPARING, OrderState.READY);
        try {
            finalize.finalizeOrder(2);
            throw new AssertionError("a ready order has no summary yet");
        } catch (IllegalStateException expected) {
            check(billing.findByOrderId(2) == null, "nothing is saved for an order that is not delivered");
        }
    }

    private static void checkRules() {
        var fare = FARES.price(LINES);
        LedgerEntry historical = new LedgerEntry(1, 1, OrderState.DELIVERED, List.of(), fare, Instant.now());
        var historicalSummary = new OrderSummary(1, "alice@example.com", "Boustan", LINES, fare, null);
        check(new BillingRecord(historicalSummary, historical).summary().deliveredAt() == null,
                "a delivered snapshot without an event retains an unknown delivery time");
        Instant delivered = Instant.parse("2026-11-09T18:00:00Z");
        LedgerEntry entry = new LedgerEntry(1, 1, OrderState.DELIVERED,
                List.of(new StateTransition(UUID.randomUUID(), delivered, "PICKED_UP", "DELIVERED")), fare,
                delivered.plusSeconds(1));
        refused(() -> new BillingRecord(new OrderSummary(1, "alice@example.com", "Boustan", LINES, fare,
                        delivered.plusSeconds(60)), entry),
                "the summary and the ledger cannot show different delivery times");
        check(new BillingRecord(new OrderSummary(1, "alice@example.com", "Boustan", LINES, fare, delivered), entry)
                .summary().deliveredAt().equals(delivered), "a matching summary and ledger entry are kept together");
    }

    private void save(long id, OrderState state) {
        orders.save(new Order(id, "alice@example.com", "Boustan", LINES, state, "",
                List.of(StateTransition.create(null, state.name()))));
    }

    private void moveTo(long id, OrderState... states) {
        for (OrderState next : states) {
            Order current = orders.findById(id);
            check(orders.replace(current, current.transitionTo(next).order()), "order moves to " + next);
        }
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
