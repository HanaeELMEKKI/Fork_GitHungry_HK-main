package application.order;

import domain.order.Order;
import domain.order.OrderError;
import domain.order.OrderLine;
import domain.order.OrderState;
import domain.order.PreparationQueue;
import technicalservices.persistence.InMemoryOrderRepository;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

// Checks command hooks, ownership and atomic acceptance under concurrent requests.
// Run from the repository root: python3 test/run_tests.py
public final class RestaurantOrderInvokerTest {
    private RestaurantOrderInvokerTest() {}

    public static void main(String[] args) throws Exception {
        var repository = new InMemoryOrderRepository();
        var queue = new PreparationQueue();
        var checks = new AtomicInteger();
        var events = new AtomicInteger();
        var invoker = new RestaurantOrderInvoker(repository, queue,
                command -> { checks.incrementAndGet(); return List.of(); },
                (before, after) -> {
                    check(before.state() == OrderState.PLACED && after.state() == OrderState.ACCEPTED,
                            "listener receives both snapshots");
                    events.incrementAndGet();
                });
        Order placed = new Order(repository.nextId(), "alice", "Boustan",
                List.of(new OrderLine("Fries", 1, 499)), OrderState.PLACED);
        repository.save(placed);
        var denied = new RestaurantOrderInvoker(repository, queue,
                command -> List.of(new OrderError("role", "Restaurant permission is required.")),
                (before, after) -> { throw new AssertionError("denied command emitted an event"); });
        check(!denied.execute(new AcceptOrder("Boustan", "1")).errors().isEmpty(), "permission can deny command");
        check(repository.findById(1).state() == OrderState.PLACED && queue.orders("Boustan").isEmpty(),
                "denial changes neither storage nor queue");
        check(invoker.execute(new AcceptOrder(" ", "bad")).errors().size() == 2, "collects form errors");
        var hidden = invoker.execute(new AcceptOrder("Other", "1"));
        var missing = invoker.execute(new AcceptOrder("Boustan", "999"));
        check(hidden.order() == null && hidden.errors().equals(missing.errors()), "other restaurant order is hidden");
        try (var executor = Executors.newFixedThreadPool(8)) {
            for (int i = 0; i < 20; i++) executor.submit(() -> invoker.execute(new AcceptOrder("Boustan", "1")));
        }
        check(repository.findById(1).state() == OrderState.ACCEPTED, "acceptance is stored");
        check(queue.orders("Boustan").equals(List.of(1L)), "concurrent requests enqueue exactly once");
        check(events.get() == 1, "one state change emits one event");
        check(checks.get() == 23, "every submitted command passes the permission hook");
        check(!CancelOrder.cancel("alice", "999999").errors().isEmpty(), "cancellation still uses its own contract");
        System.out.println("RestaurantOrderInvokerTest passed");
    }

    private static void check(boolean condition, String label) {
        if (!condition) throw new AssertionError(label);
    }
}
