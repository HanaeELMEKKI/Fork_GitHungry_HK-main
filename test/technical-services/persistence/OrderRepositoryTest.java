package technicalservices.persistence;

import domain.order.Order;
import domain.order.OrderLine;
import domain.order.OrderState;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executors;

// Run from the repository root: python3 test/run_tests.py
public final class OrderRepositoryTest {
    private OrderRepositoryTest() {}

    public static void main(String[] args) throws Exception {
        OrderRepository repository = new InMemoryOrderRepository();
        List<OrderLine> lines = new ArrayList<>(List.of(new OrderLine("Fries", 1, 499)));
        Order first = new Order(repository.nextId(), "alice", "Boustan", lines, OrderState.PLACED);
        repository.save(first);
        lines.clear();
        check(repository.findById(first.id()).lines().size() == 1, "items are copied");
        check(repository.findById(999) == null, "unknown order is absent");
        check(repository.findByRestaurant("Other").isEmpty(), "restaurants are separate");
        List<Order> snapshot = repository.findByRestaurant("Boustan");
        Order cancelled = new Order(first.id(), "alice", "Boustan", first.lines(), OrderState.CANCELLED);
        check(repository.replace(first, cancelled), "stored order can be replaced");
        cancelled = repository.findById(first.id());
        check(!repository.replace(first, first), "stale update cannot overwrite cancellation");
        check(snapshot.get(0).state() == OrderState.PLACED, "query returns a snapshot");
        check(repository.findById(first.id()).state() == OrderState.CANCELLED, "new state is stored");
        try {
            repository.save(first);
            throw new AssertionError("duplicate id was allowed");
        } catch (IllegalArgumentException expected) {
            check(repository.findById(first.id()).equals(cancelled), "duplicate save leaves order intact");
        }
        try (var executor = Executors.newFixedThreadPool(4)) {
            for (int i = 0; i < 100; i++) {
                executor.submit(() -> repository.save(new Order(repository.nextId(), "alice", "Boustan",
                        first.lines(), OrderState.PLACED)));
            }
        }
        check(repository.findByRestaurant("Boustan").size() == 101, "concurrent saves have unique ids");
        System.out.println("OrderRepositoryTest passed");
    }

    private static void check(boolean condition, String label) {
        if (!condition) throw new AssertionError(label);
    }
}
