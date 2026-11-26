package domain.pricing;

import java.util.Objects;

// One line of a fare, such as the delivery fee. A charge that does not apply is kept at 0 cents
// so the order summary always shows the same rows.
public record Charge(ChargeType type, long cents) {

    public Charge {
        Objects.requireNonNull(type, "type");
        if (cents < 0) {
            throw new IllegalArgumentException(type.label() + " cannot be negative.");
        }
    }
}
