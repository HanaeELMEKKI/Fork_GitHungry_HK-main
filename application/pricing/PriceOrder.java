package application.pricing;

import domain.order.Order;
import domain.pricing.Fare;
import domain.pricing.FareCalculator;
import technicalservices.persistence.Database;

// Pricing use case: what an order costs with the values from pricing.properties.
// The ledger and the order summary after delivery should both price through here, so they always agree.
public final class PriceOrder {

    private PriceOrder() {}

    public static Fare price(Order order) {
        return FareCalculator.from(Database.getInstance().pricing()).price(order.lines());
    }
}
