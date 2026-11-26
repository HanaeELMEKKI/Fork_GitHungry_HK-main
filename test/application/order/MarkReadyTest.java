package application.order;

import domain.order.Order;
import domain.order.OrderLine;
import domain.order.OrderState;
import domain.order.PreparationQueue;
import technicalservices.persistence.InMemoryOrderRepository;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

// Checks that only preparing orders become ready and remain visible for pickup.
// Run from the repository root: python3 test/run_tests.py
public final class MarkReadyTest {
    private MarkReadyTest() {}

    public static void main(String[] args) throws Exception {
        var repository = new InMemoryOrderRepository();
        var queue = new PreparationQueue();
        var events = new AtomicInteger();
        var invoker = new RestaurantOrderInvoker(repository, queue, command -> List.of(),
                (before, after) -> events.incrementAndGet());
        for (OrderState state : OrderState.values()) {
            if (state == OrderState.PREPARING) continue;
            Order order = new Order(repository.nextId(), "alice", "Boustan",
                    List.of(new OrderLine("Fries", 1, 499)), state,
                    state == OrderState.REJECTED ? "Unavailable" : "");
            repository.save(order);
            check(!invoker.execute(new MarkReady("Boustan", String.valueOf(order.id()))).errors().isEmpty(),
                    state + " cannot become ready");
            check(repository.findById(order.id()).equals(order), "failed ready action changes nothing");
        }
        Order preparing = new Order(repository.nextId(), "alice", "Paused Grill",
                List.of(new OrderLine("Burger", 1, 999)), OrderState.PREPARING);
        repository.save(preparing);
        check(invoker.execute(new MarkReady("Other", String.valueOf(preparing.id()))).errors().get(0).message()
                .equals("Order was not found."), "ownership is checked for ready too");
        try (var executor = Executors.newFixedThreadPool(4)) {
            for (int i = 0; i < 10; i++) executor.submit(() -> invoker.execute(new MarkReady("Paused Grill", String.valueOf(preparing.id()))));
        }
        check(repository.findById(preparing.id()).state() == OrderState.READY, "paused restaurant can mark existing order ready");
        check(events.get() == 1, "repeated ready requests emit one event");
        check(repository.findByRestaurant("Paused Grill").stream().anyMatch(order -> order.state() == OrderState.READY),
                "ready order remains available for pickup lookup");
        check(queue.orders("Paused Grill").isEmpty(), "ready does not add an order to waiting queue");
        System.out.println("MarkReadyTest passed");
    }

    private static void check(boolean condition, String label) {
        if (!condition) throw new AssertionError(label);
    }
}
