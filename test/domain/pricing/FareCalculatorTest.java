package domain.pricing;

import domain.order.OrderLine;

import java.util.List;

// Checks the fare math by hand, the same way the demonstrator will (R-PRC-01).
// Run from the repository root: python test/run_tests.py
public final class FareCalculatorTest {

    // Same values as pricing.properties, kept here so a config change cannot hide a math bug
    private static final PricingConfig CONFIG = new PricingConfig(399, 200, 1500, 250);

    private FareCalculatorTest() {}

    public static void main(String[] args) {
        checkHandWorkedFares();
        checkThreshold();
        checkDeterministic();
        checkSwappingRules();
        checkBadInput();
        System.out.println("FareCalculatorTest passed");
    }

    private static void checkHandWorkedFares() {
        FareCalculator calculator = FareCalculator.from(CONFIG);

        // 2 x 12.99 = 25.98, no surcharge: 25.98 + 3.99 + 2.00 = 31.97
        Fare big = calculator.price(List.of(line("Shawarma", 2, 1299)));
        check(big.subtotalCents() == 2598, "subtotal multiplies quantity by price");
        check(big.cents(ChargeType.DELIVERY_FEE) == 399, "delivery fee is added");
        check(big.cents(ChargeType.SERVICE_FEE) == 200, "service fee is added");
        check(big.cents(ChargeType.SMALL_ORDER_SURCHARGE) == 0, "no surcharge at or above the threshold");
        check(big.totalCents() == 3197, "total for a regular order");

        // 4.99 is under 15.00: 4.99 + 3.99 + 2.00 + 2.50 = 13.48
        Fare small = calculator.price(List.of(line("Fries", 1, 499)));
        check(small.cents(ChargeType.SMALL_ORDER_SURCHARGE) == 250, "surcharge on a small order");
        check(small.totalCents() == 1348, "total for a small order");

        // 12.99 + 2 x 4.99 = 22.97: 22.97 + 3.99 + 2.00 = 28.96
        Fare mixed = calculator.price(List.of(line("Shawarma", 1, 1299), line("Fries", 2, 499)));
        check(mixed.subtotalCents() == 2297 && mixed.totalCents() == 2896, "lines are added together");

        check(big.charges().stream().map(Charge::type).toList().equals(List.of(ChargeType.DELIVERY_FEE,
                ChargeType.SERVICE_FEE, ChargeType.SMALL_ORDER_SURCHARGE)), "every charge is listed in order");
        try {
            big.charges().add(new Charge(ChargeType.SERVICE_FEE, 1));
            throw new AssertionError("charges must not be editable");
        } catch (UnsupportedOperationException e) {
            // Expected: a fare cannot change after it is computed.
        }
    }

    private static void checkThreshold() {
        FareCalculator calculator = FareCalculator.from(CONFIG);
        check(calculator.price(List.of(line("A", 1, 1499))).cents(ChargeType.SMALL_ORDER_SURCHARGE) == 250,
                "one cent under the threshold pays the surcharge");
        check(calculator.price(List.of(line("A", 1, 1500))).cents(ChargeType.SMALL_ORDER_SURCHARGE) == 0,
                "exactly at the threshold pays no surcharge");
        check(calculator.price(List.of(line("Free sample", 1, 0))).totalCents() == 849,
                "a free item still pays fees and the surcharge");
    }

    private static void checkDeterministic() {
        List<OrderLine> lines = List.of(line("Shawarma", 1, 1299), line("Fries", 3, 499));
        Fare first = FareCalculator.from(CONFIG).price(lines);
        for (int i = 0; i < 100; i++) {
            check(FareCalculator.from(CONFIG).price(lines).equals(first), "same order gives the same fare");
        }
        check(FareCalculator.from(CONFIG).price(List.of(lines.get(1), lines.get(0))).equals(first),
                "line order does not change the fare");
    }

    private static void checkSwappingRules() {
        List<OrderLine> lines = List.of(line("Fries", 1, 499));
        Fare none = new FareCalculator(List.of()).price(lines);
        check(none.charges().isEmpty() && none.totalCents() == 499, "no rules means only the order lines");

        PricingRule tip = subtotal -> new Charge(ChargeType.SERVICE_FEE, subtotal / 10);
        Fare custom = new FareCalculator(List.of(tip)).price(lines);
        check(custom.totalCents() == 548, "a new rule plugs in without changing the calculator");

        Fare noSurcharge = FareCalculator.from(new PricingConfig(399, 200, 1500, 0)).price(lines);
        check(noSurcharge.totalCents() == 1098, "a zero surcharge in the config turns it off");
    }

    private static void checkBadInput() {
        FareCalculator calculator = FareCalculator.from(CONFIG);
        expectFailure(() -> calculator.price(List.of()), IllegalArgumentException.class, "empty order");
        expectFailure(() -> calculator.price(null), IllegalArgumentException.class, "missing lines");
        expectFailure(() -> calculator.price(List.of(line("A", 0, 100))), IllegalArgumentException.class,
                "zero quantity");
        expectFailure(() -> calculator.price(List.of(line("A", 1, -1))), IllegalArgumentException.class,
                "negative price");
        Fare huge = calculator.price(List.of(line("A", Integer.MAX_VALUE, Integer.MAX_VALUE)));
        check(huge.subtotalCents() == (long) Integer.MAX_VALUE * Integer.MAX_VALUE, "large orders do not wrap around");
        PricingRule broken = subtotal -> new Charge(ChargeType.SERVICE_FEE, Long.MAX_VALUE);
        expectFailure(() -> new FareCalculator(List.of(broken)).price(List.of(line("A", 1, 1))),
                ArithmeticException.class, "overflowing total");
        expectFailure(() -> new Fare(100, List.of(new Charge(ChargeType.SERVICE_FEE, 50)), 100),
                IllegalArgumentException.class, "fare total must match its parts");
        expectFailure(() -> new FlatFeeRule(ChargeType.DELIVERY_FEE, -1), IllegalArgumentException.class,
                "negative flat fee");
        expectFailure(() -> new SmallOrderSurchargeRule(1500, -1), IllegalArgumentException.class,
                "negative surcharge");
    }

    private static OrderLine line(String name, int quantity, int unitPriceCents) {
        return new OrderLine(name, quantity, unitPriceCents);
    }

    private static void expectFailure(Runnable action, Class<? extends RuntimeException> type, String label) {
        try {
            action.run();
        } catch (RuntimeException e) {
            check(type.isInstance(e), label + " throws " + type.getSimpleName());
            return;
        }
        throw new AssertionError(label + " must fail");
    }

    private static void check(boolean condition, String label) {
        if (!condition) throw new AssertionError(label);
    }
}
