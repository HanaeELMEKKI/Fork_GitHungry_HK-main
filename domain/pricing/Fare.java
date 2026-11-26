package domain.pricing;

import java.util.List;

// What an order costs: the order lines, each charge on top, and the total. All amounts are in cents.
public record Fare(long subtotalCents, List<Charge> charges, long totalCents) {

    public Fare {
        if (subtotalCents < 0) {
            throw new IllegalArgumentException("Subtotal cannot be negative.");
        }
        charges = List.copyOf(charges);
        long expected = subtotalCents;
        for (Charge charge : charges) {
            expected = Math.addExact(expected, charge.cents());
        }
        if (totalCents != expected) {
            throw new IllegalArgumentException("Total must be the subtotal plus every charge.");
        }
    }

    // 0 when the fare has no charge of that type
    public long cents(ChargeType type) {
        long cents = 0;
        for (Charge charge : charges) {
            if (charge.type() == type) {
                cents += charge.cents();
            }
        }
        return cents;
    }
}
