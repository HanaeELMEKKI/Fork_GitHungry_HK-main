package application.pricing;

import domain.order.Order;
import domain.order.OrderState;
import domain.pricing.BillingRecord;
import domain.pricing.Fare;
import domain.pricing.LedgerEntry;
import domain.pricing.OrderSummary;
import technicalservices.persistence.BillingRepository;
import technicalservices.persistence.Database;
import technicalservices.persistence.OrderRepository;

import java.time.Instant;
import java.util.Objects;
import java.util.function.Function;

// PRC application operation: prices one delivered order and atomically records its receipt and charge.
public final class FinalizeDeliveredOrder {
    private final OrderRepository orders;
    private final BillingRepository billing;
    private final Function<Order, Fare> fareCalculation;

    public FinalizeDeliveredOrder(OrderRepository orders, BillingRepository billing, Function<Order, Fare> fareCalculation) {
        this.orders = Objects.requireNonNull(orders);
        this.billing = Objects.requireNonNull(billing);
        this.fareCalculation = Objects.requireNonNull(fareCalculation);
    }

    public static FinalizeDeliveredOrder shared() {
        Database database = Database.getInstance();
        return new FinalizeDeliveredOrder(database.orders(), database.billing(), PriceOrder::price);
    }

    public Result finalizeOrder(long orderId) {
        Order order = orders.findById(orderId);
        if (order == null) throw new IllegalArgumentException("Order was not found for billing.");
        synchronized (billing) {
            BillingRecord existing = billing.findByOrderId(orderId);
            if (order.state() != OrderState.DELIVERED
                    && (order.state() != OrderState.REFUNDED || existing == null)) {
                throw new IllegalStateException("Only delivered orders can be billed.");
            }
            if (existing != null) return new Result(existing, false);
            Fare fare = fareCalculation.apply(order);
            LedgerEntry entry = ledgerEntry(order, fare);
            BillingRecord created = new BillingRecord(orderSummary(order, entry), entry);
            if (billing.saveIfAbsent(created)) return new Result(created, true);
            // A concurrent or retried call completed while this call was calculating; return that one result.
            BillingRecord persisted = billing.findByOrderId(orderId);
            if (persisted != null) return new Result(persisted, false);
            throw new IllegalStateException("Billing record was not persisted.");
        }
    }

    // Order summary generation: the receipt the customer sees, with the same charges and delivery time as the ledger
    private static OrderSummary orderSummary(Order order, LedgerEntry entry) {
        return new OrderSummary(order.id(), order.customerId(), order.restaurantName(), order.lines(), entry.fare(),
                entry.timeOf(OrderState.DELIVERED));
    }

    // Ledger recording: keeps the order's final state and state change times with the charge,
    // so the ledger still shows them if the order changes later
    private LedgerEntry ledgerEntry(Order order, Fare fare) {
        return new LedgerEntry(billing.nextLedgerEntryId(), order.id(), order.state(), order.history(), fare,
                Instant.now());
    }

    public record Result(BillingRecord record, boolean created) {}
}
