package domain.order;

import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

// Sets preparation order with an unbounded FIFO queue for each restaurant.
public final class PreparationQueue {
    private final Map<String, LinkedHashSet<Long>> queues = new HashMap<>();

    // Repeating an enqueue keeps the original position. There is no capacity limit.
    public synchronized void enqueue(Order order) {
        if (order.state() != OrderState.ACCEPTED) {
            throw new IllegalArgumentException("Only accepted orders enter the preparation queue.");
        }
        queues.computeIfAbsent(order.restaurantName(), name -> new LinkedHashSet<>()).add(order.id());
    }

    public synchronized Long head(String restaurantName) {
        LinkedHashSet<Long> queue = queues.get(restaurantName);
        return queue == null || queue.isEmpty() ? null : queue.iterator().next();
    }

    // An accepted order may start preparing only from the head of its restaurant's queue; null when it may start
    public synchronized OrderError startError(String restaurantName, Order order) {
        if (order.state() == OrderState.ACCEPTED) {
            Long head = head(restaurantName);
            if (head == null || head != order.id()) {
                return new OrderError("queue", "Only the first queued order can start preparing.");
            }
        }
        return null;
    }

    // Removes only the head after it starts preparing; an out-of-turn order stays queued.
    public synchronized boolean removeHead(String restaurantName, long orderId) {
        Long first = head(restaurantName);
        if (first == null || first != orderId) return false;
        LinkedHashSet<Long> queue = queues.get(restaurantName);
        queue.remove(orderId);
        if (queue.isEmpty()) queues.remove(restaurantName);
        return true;
    }

    // Empties every restaurant's queue, used by the simulator reset
    public synchronized void clear() {
        queues.clear();
    }

    public synchronized List<Long> orders(String restaurantName) {
        LinkedHashSet<Long> queue = queues.get(restaurantName);
        return queue == null ? List.of() : List.copyOf(queue);
    }
}
