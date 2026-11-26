package technicalservices.persistence;

import domain.order.Order;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

// Keeps immutable order snapshots in memory until a database adapter is available.
public final class InMemoryOrderRepository implements OrderRepository {
    private final Map<Long, Order> orders = new LinkedHashMap<>();
    private long nextId = 1;

    @Override
    public synchronized long nextId() {
        return nextId++;
    }

    @Override
    public synchronized void save(Order order) {
        Objects.requireNonNull(order, "order");
        if (orders.putIfAbsent(order.id(), order) != null) {
            throw new IllegalArgumentException("Order id is already stored.");
        }
        nextId = Math.max(nextId, order.id() + 1);
    }

    @Override
    public synchronized Order findById(long id) {
        return orders.get(id);
    }

    @Override
    public synchronized boolean replace(Order expected, Order replacement) {
        Objects.requireNonNull(expected, "expected");
        Objects.requireNonNull(replacement, "replacement");
        expected.requireSameOrder(replacement);
        if (!expected.equals(orders.get(expected.id()))) {
            return false;
        }
        // The domain refuses a skipped or backwards state and adds the change to the history
        orders.put(expected.id(), expected.recordTransition(replacement));
        return true;
    }

    @Override
    public synchronized List<Order> findByRestaurant(String restaurantName) {
        return orders.values().stream()
                .filter(order -> order.restaurantName().equals(restaurantName)).toList();
    }

    @Override
    public synchronized void clear() {
        orders.clear();
        nextId = 1;
    }
}
