package domain.pricing;

import java.time.Instant;
import java.util.Objects;

/** A separate refund fact; the positive amount is supplied by the refund application operation. */
public record RefundLedgerEntry(long entryId, long orderId, long amountCents, Instant recordedAt) {
    public RefundLedgerEntry {
        if (entryId < 1) throw new IllegalArgumentException("Ledger entry id must be positive.");
        if (orderId < 1) throw new IllegalArgumentException("Order id must be positive.");
        if (amountCents < 1) throw new IllegalArgumentException("Refund amount must be positive.");
        Objects.requireNonNull(recordedAt, "recordedAt");
    }
}
