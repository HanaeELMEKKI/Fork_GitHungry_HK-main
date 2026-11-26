package domain.delivery;

/** Current delivery assignment; it contains no dispatch-selection policy. */
public record Assignment(String courierId, long orderId) {
    public Assignment {
        if (courierId == null || courierId.isBlank() || orderId < 1) {
            throw new IllegalArgumentException("Assignment needs a courier and order.");
        }
    }
}
