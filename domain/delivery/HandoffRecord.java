package domain.delivery;

import java.time.Instant;
import java.util.Objects;

/** Stored handoff facts; lifecycle validation belongs to the delivery operations. */
public record HandoffRecord(long orderId, String courierId, Type type, Instant occurredAt) {
    public HandoffRecord {
        if (orderId < 1 || courierId == null || courierId.isBlank()) {
            throw new IllegalArgumentException("A handoff needs an order and a courier.");
        }
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(occurredAt, "occurredAt");
    }

    public enum Type { PICKUP, DELIVERY }
}
