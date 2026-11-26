package domain.delivery;

import java.util.HashMap;
import java.util.Map;

public final class CourierOffers {
    private final Map<String, Long> orderByCourier = new HashMap<>();

    public synchronized void offer(String courierId, long orderId) { orderByCourier.put(courierId, orderId); }
    public synchronized Long orderFor(String courierId) { return orderByCourier.get(courierId); }
    public synchronized boolean isOffered(long orderId) { return orderByCourier.containsValue(orderId); }
    public synchronized void remove(String courierId) { orderByCourier.remove(courierId); }
    public synchronized void clear() { orderByCourier.clear(); }
}
