package domain.delivery;

/** Existing DLV queue state in insertion/priority order. */
public record DispatchQueueEntry(long orderId, String restaurantId, String status) {
    public DispatchQueueEntry {
        if (orderId < 1 || restaurantId == null || restaurantId.isBlank()
                || status == null || status.isBlank()) {
            throw new IllegalArgumentException("A dispatch entry needs an order, restaurant, and status.");
        }
    }
}
