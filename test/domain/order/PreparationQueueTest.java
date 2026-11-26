package domain.order;

import java.util.List;

// Checks acceptance order, independent queues and unlimited queue size.
// Run from the repository root: python3 test/run_tests.py
public final class PreparationQueueTest {
    private PreparationQueueTest() {}

    public static void main(String[] args) {
        PreparationQueue queue = new PreparationQueue();
        queue.enqueue(order(30, "Boustan"));
        queue.enqueue(order(10, "Boustan"));
        queue.enqueue(order(20, "Other"));
        check(queue.orders("Boustan").equals(List.of(30L, 10L)), "FIFO uses acceptance order, not order id");
        check(queue.orders("Other").equals(List.of(20L)), "restaurants have independent queues");
        queue.enqueue(order(30, "Boustan"));
        check(queue.orders("Boustan").equals(List.of(30L, 10L)), "repeat does not duplicate or reorder");
        check(!queue.removeHead("Boustan", 10), "cannot remove an order out of turn");
        List<Long> snapshot = queue.orders("Boustan");
        check(queue.removeHead("Boustan", 30) && queue.head("Boustan") == 10L, "head advances in order");
        check(snapshot.equals(List.of(30L, 10L)), "queue view is a snapshot");
        check(queue.head("Other") == 20L, "other queue did not change");
        check(queue.removeHead("Boustan", 10) && queue.head("Boustan") == null, "empty queue has no head");
        check(!queue.removeHead("Missing", 1), "removing from empty queue does nothing");
        for (int i = 1; i <= 5000; i++) queue.enqueue(order(i, "Busy"));
        check(queue.orders("Busy").size() == 5000, "no accepted order is refused");
        for (int i = 1; i <= 5000; i++) check(queue.removeHead("Busy", i), "arrival order is kept " + i);
        check(queue.orders("Busy").isEmpty(), "all queued orders can be prepared");
        System.out.println("PreparationQueueTest passed");
    }

    private static Order order(long id, String restaurant) {
        return new Order(id, "alice", restaurant, List.of(new OrderLine("Fries", 1, 499)), OrderState.ACCEPTED);
    }

    private static void check(boolean condition, String label) {
        if (!condition) throw new AssertionError(label);
    }
}
