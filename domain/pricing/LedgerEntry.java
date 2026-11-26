package domain.pricing;

import domain.common.StateTransition;
import domain.order.OrderState;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

// One charge in the billing ledger (R-PRC-03): the order's final state, when each of its state changes
// happened, and what it was charged with every fee. It is written once when the order is delivered and
// never changed after, so a refund will be its own entry instead of an edit to this one.
public record LedgerEntry(long entryId, long orderId, OrderState orderState, List<StateTransition> stateTimes,
                          Fare fare, Instant recordedAt) {
    public LedgerEntry {
        if (entryId < 1) throw new IllegalArgumentException("Ledger entry id must be positive.");
        if (orderId < 1) throw new IllegalArgumentException("Order id must be positive.");
        if (orderState != OrderState.DELIVERED) {
            throw new IllegalArgumentException("Only a delivered order can be charged.");
        }
        stateTimes = List.copyOf(stateTimes);
        Objects.requireNonNull(fare, "fare");
        Objects.requireNonNull(recordedAt, "recordedAt");
    }

    public long totalCents() {
        return fare.totalCents();
    }

    // Delivery fee, service fee and surcharge together
    public long feesCents() {
        return fare.totalCents() - fare.subtotalCents();
    }

    // When the order got to this state, or null if it never did
    public Instant timeOf(OrderState state) {
        for (StateTransition change : stateTimes) {
            if (state.name().equals(change.toState())) return change.occurredAt();
        }
        return null;
    }
}
