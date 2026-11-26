package domain.delivery;

// Which courier delivered an order, kept after the courier is free again so their history can list it
public record CompletedDelivery(long orderId, String courierId) {
    public CompletedDelivery {
        if (orderId < 1 || courierId == null || courierId.isBlank()) {
            throw new IllegalArgumentException("A completed delivery needs an order and a courier.");
        }
    }
}
