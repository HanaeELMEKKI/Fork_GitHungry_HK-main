package domain.pricing;

// The charges a fare can have on top of the order lines, in the order they are shown.
public enum ChargeType {
    DELIVERY_FEE("Delivery fee"),
    SERVICE_FEE("Service fee"),
    SMALL_ORDER_SURCHARGE("Small-order surcharge");

    private final String label;

    ChargeType(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
