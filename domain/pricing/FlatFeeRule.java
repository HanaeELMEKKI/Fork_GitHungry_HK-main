package domain.pricing;

import java.util.Objects;

// Concrete strategy: the same fee on every order. Used for both the delivery fee and the service fee.
public final class FlatFeeRule implements PricingRule {

    private final ChargeType type;
    private final int feeCents;

    public FlatFeeRule(ChargeType type, int feeCents) {
        this.type = Objects.requireNonNull(type, "type");
        if (feeCents < 0) {
            throw new IllegalArgumentException(type.label() + " cannot be negative.");
        }
        this.feeCents = feeCents;
    }

    @Override
    public Charge charge(long subtotalCents) {
        return new Charge(type, feeCents);
    }
}
