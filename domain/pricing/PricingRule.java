package domain.pricing;

// Strategy: one rule for one charge on top of the order lines. FareCalculator runs every rule the same way,
// so a fee can be added or changed by writing a new rule instead of editing the calculator.
// A rule only looks at the subtotal and its own configured values, so the same order always gets
// the same charge (R-PRC-01).
public interface PricingRule {

    Charge charge(long subtotalCents);
}
