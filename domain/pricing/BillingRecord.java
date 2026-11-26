package domain.pricing;

import domain.order.OrderState;

import java.util.Objects;

// Summary and ledger are persisted as one logical billing result for idempotent recovery.
public record BillingRecord(OrderSummary summary, LedgerEntry ledgerEntry) {
    public BillingRecord {
        Objects.requireNonNull(summary, "summary");
        Objects.requireNonNull(ledgerEntry, "ledgerEntry");
        if (summary.orderId() != ledgerEntry.orderId()) {
            throw new IllegalArgumentException("Summary and ledger entry must belong to the same order.");
        }
        if (!summary.fare().equals(ledgerEntry.fare())) {
            throw new IllegalArgumentException("Ledger charges must match the summary fare.");
        }
        if (!Objects.equals(summary.deliveredAt(), ledgerEntry.timeOf(OrderState.DELIVERED))) {
            throw new IllegalArgumentException("Summary and ledger must show the same delivery time.");
        }
    }
}
