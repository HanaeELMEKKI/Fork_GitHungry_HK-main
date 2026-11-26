package domain.pricing;

import domain.order.OrderLine;

import java.util.ArrayList;
import java.util.List;

// Strategy context: adds up the order lines, then asks each pricing rule for its charge.
// It only depends on the PricingRule interface, never on a specific fee.
public final class FareCalculator {

    private final List<PricingRule> rules;

    public FareCalculator(List<PricingRule> rules) {
        this.rules = List.copyOf(rules);
    }

    // The rules this app uses, built from pricing.properties: delivery fee, service fee, small-order surcharge
    public static FareCalculator from(PricingConfig config) {
        return new FareCalculator(List.of(
                new FlatFeeRule(ChargeType.DELIVERY_FEE, config.deliveryFeeCents()),
                new FlatFeeRule(ChargeType.SERVICE_FEE, config.serviceFeeCents()),
                new SmallOrderSurchargeRule(config.smallOrderThresholdCents(), config.smallOrderSurchargeCents())));
    }

    // Uses whole cents only, so there is no rounding and the same lines always give the same fare (R-PRC-01).
    // Throws ArithmeticException instead of wrapping around if an amount is too large.
    public Fare price(List<OrderLine> lines) {
        if (lines == null || lines.isEmpty()) {
            throw new IllegalArgumentException("An order needs at least one item to be priced.");
        }
        long subtotal = 0;
        for (OrderLine line : lines) {
            if (line.quantity() < 1 || line.unitPriceCents() < 0) {
                throw new IllegalArgumentException("Cannot price " + line.itemName() + ": bad quantity or price.");
            }
            subtotal = Math.addExact(subtotal, Math.multiplyExact((long) line.quantity(), line.unitPriceCents()));
        }
        List<Charge> charges = new ArrayList<>();
        long total = subtotal;
        for (PricingRule rule : rules) {
            Charge charge = rule.charge(subtotal);
            charges.add(charge);
            total = Math.addExact(total, charge.cents());
        }
        return new Fare(subtotal, charges, total);
    }
}
