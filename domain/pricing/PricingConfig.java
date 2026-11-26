package domain.pricing;

// Pricing values read from technical-services/config/pricing.properties (R-PRC-01). All amounts are in cents.
// An order whose subtotal is below smallOrderThresholdCents pays smallOrderSurchargeCents on top of the fees.
public record PricingConfig(int deliveryFeeCents, int serviceFeeCents, int smallOrderThresholdCents,
                            int smallOrderSurchargeCents) {

    public PricingConfig {
        requireNotNegative(deliveryFeeCents, "Delivery fee");
        requireNotNegative(serviceFeeCents, "Service fee");
        requireNotNegative(smallOrderThresholdCents, "Small-order threshold");
        requireNotNegative(smallOrderSurchargeCents, "Small-order surcharge");
    }

    private static void requireNotNegative(int cents, String name) {
        if (cents < 0) {
            throw new IllegalArgumentException(name + " cannot be negative.");
        }
    }
}
