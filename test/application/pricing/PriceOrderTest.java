package application.pricing;

import domain.order.Order;
import domain.order.OrderLine;
import domain.order.OrderState;
import domain.pricing.ChargeType;
import domain.pricing.Fare;
import domain.pricing.PricingConfig;
import technicalservices.persistence.Database;

import java.util.List;

// Checks that orders are priced with the values from pricing.properties.
// Run from the repository root: python test/run_tests.py
public final class PriceOrderTest {

    private PriceOrderTest() {}

    public static void main(String[] args) {
        PricingConfig config = Database.getInstance().pricing();
        Order order = new Order(1, "customer@demo.example", "Boustan",
                List.of(new OrderLine("Shawarma", 1, 1299), new OrderLine("Fries", 1, 499)), OrderState.READY);
        Fare fare = PriceOrder.price(order);
        check(fare.subtotalCents() == 1798, "subtotal comes from the order lines");
        check(fare.cents(ChargeType.DELIVERY_FEE) == config.deliveryFeeCents(), "delivery fee comes from config");
        check(fare.cents(ChargeType.SERVICE_FEE) == config.serviceFeeCents(), "service fee comes from config");
        check(fare.totalCents() == expectedTotal(config, 1798), "total uses the configured values");
        check(PriceOrder.price(order).equals(fare), "pricing the same order twice gives the same fare");

        Order small = new Order(2, "customer@demo.example", "Boustan", List.of(new OrderLine("Fries", 1, 499)),
                OrderState.PLACED);
        check(PriceOrder.price(small).totalCents() == expectedTotal(config, 499), "small orders use the config too");
        System.out.println("PriceOrderTest passed");
    }

    private static long expectedTotal(PricingConfig config, long subtotal) {
        long surcharge = subtotal < config.smallOrderThresholdCents() ? config.smallOrderSurchargeCents() : 0;
        return subtotal + config.deliveryFeeCents() + config.serviceFeeCents() + surcharge;
    }

    private static void check(boolean condition, String label) {
        if (!condition) throw new AssertionError(label);
    }
}
