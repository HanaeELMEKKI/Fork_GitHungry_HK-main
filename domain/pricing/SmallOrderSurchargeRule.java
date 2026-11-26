package domain.pricing;

// Concrete strategy: adds the surcharge only when the order lines come to less than the threshold.
// A subtotal exactly at the threshold pays no surcharge.
public final class SmallOrderSurchargeRule implements PricingRule {

    private final int thresholdCents;
    private final int surchargeCents;

    public SmallOrderSurchargeRule(int thresholdCents, int surchargeCents) {
        if (thresholdCents < 0 || surchargeCents < 0) {
            throw new IllegalArgumentException("Small-order threshold and surcharge cannot be negative.");
        }
        this.thresholdCents = thresholdCents;
        this.surchargeCents = surchargeCents;
    }

    @Override
    public Charge charge(long subtotalCents) {
        long cents = subtotalCents < thresholdCents ? surchargeCents : 0;
        return new Charge(ChargeType.SMALL_ORDER_SURCHARGE, cents);
    }
}
