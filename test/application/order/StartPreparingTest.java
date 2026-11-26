package application.order;

import domain.order.Order;
import domain.order.OrderLine;
import domain.order.OrderState;
import domain.order.PreparationQueue;
import technicalservices.persistence.InMemoryOrderRepository;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

// Checks preparation order, paused restaurants and simultaneous prepare requests.
// Run from the repository root: python3 test/run_tests.py
public final class StartPreparingTest {
    private StartPreparingTest() {}

    public static void main(String[] args) throws Exception {
        var repository = new InMemoryOrderRepository();
        var queue = new PreparationQueue();
        var changes = new AtomicInteger();
        var invoker = new RestaurantOrderInvoker(repository, queue, command -> List.of(),
                (before, after) -> changes.incrementAndGet());
        Order first = accepted(repository, queue, "Boustan");
        Order second = accepted(repository, queue, "Boustan");
        var outOfTurn = invoker.execute(new StartPreparing("Boustan", String.valueOf(second.id())));
        check(outOfTurn.errors().size() == 1 && outOfTurn.errors().get(0).field().equals("queue"), "second order cannot start first");
        check(repository.findById(second.id()).state() == OrderState.ACCEPTED
                && queue.head("Boustan") == first.id(), "out-of-turn attempt changes nothing");
        check(invoker.execute(new StartPreparing("Other", String.valueOf(first.id()))).errors().get(0).message()
                .equals("Order was not found."), "other restaurant cannot prepare order");
        try (var executor = Executors.newFixedThreadPool(4)) {
            for (int i = 0; i < 10; i++) executor.submit(() -> invoker.execute(new StartPreparing("Boustan", String.valueOf(first.id()))));
        }
        check(repository.findById(first.id()).state() == OrderState.PREPARING, "head starts preparing");
        check(changes.get() == 1 && queue.head("Boustan") == second.id(), "head removed and event emitted exactly once");
        check(invoker.execute(new StartPreparing("Boustan", String.valueOf(second.id()))).errors().isEmpty(), "next order can now start");
        check(queue.head("Boustan") == null, "started orders leave queue");
        Order paused = accepted(repository, queue, "Paused Grill");
        check(!PlaceOrder.place("alice", "Paused Grill", List.of(new OrderLine("Burger", 1, 999))).errors().isEmpty(),
                "paused restaurant refuses new orders");
        check(invoker.execute(new StartPreparing("Paused Grill", String.valueOf(paused.id()))).errors().isEmpty(),
                "paused restaurant can prepare an existing accepted order");
        Order unqueued = new Order(repository.nextId(), "alice", "Boustan", first.lines(), OrderState.ACCEPTED);
        repository.save(unqueued);
        check(!invoker.execute(new StartPreparing("Boustan", String.valueOf(unqueued.id()))).errors().isEmpty(),
                "accepted order missing from queue cannot jump ahead");
        Order placed = new Order(repository.nextId(), "alice", "Boustan", first.lines(), OrderState.PLACED);
        repository.save(placed);
        check(invoker.execute(new StartPreparing("Boustan", String.valueOf(placed.id()))).errors().get(0).field().equals("state"),
                "placed order cannot skip acceptance");
        System.out.println("StartPreparingTest passed");
    }

    private static Order accepted(InMemoryOrderRepository repository, PreparationQueue queue, String restaurant) {
        Order order = new Order(repository.nextId(), "alice", restaurant,
                List.of(new OrderLine("Fries", 1, 499)), OrderState.ACCEPTED);
        repository.save(order);
        queue.enqueue(order);
        return order;
    }

    private static void check(boolean condition, String label) {
        if (!condition) throw new AssertionError(label);
    }
}
