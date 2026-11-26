package application.order;

import domain.order.Order;
import domain.order.OrderLine;
import domain.order.OrderState;
import domain.order.PreparationQueue;
import technicalservices.persistence.InMemoryOrderRepository;
import java.util.List;
import java.util.concurrent.Executors;

// Checks accept/reject ownership, reasons, queue order and racing actions.
// Run from the repository root: python3 test/run_tests.py
public final class AcceptRejectOrderTest {
    private AcceptRejectOrderTest() {}

    public static void main(String[] args) throws Exception {
        var repository = new InMemoryOrderRepository();
        var queue = new PreparationQueue();
        var invoker = new RestaurantOrderInvoker(repository, queue, command -> List.of(), (before, after) -> {});
        Order first = placed(repository, "Boustan");
        Order second = placed(repository, "Boustan");
        var accepted = invoker.execute(new AcceptOrder("Boustan", String.valueOf(second.id())));
        check(accepted.errors().isEmpty() && accepted.order().state() == OrderState.ACCEPTED, "placed order is accepted");
        check(invoker.execute(new AcceptOrder("Boustan", String.valueOf(first.id()))).errors().isEmpty(), "first order accepted later");
        check(queue.orders("Boustan").equals(List.of(second.id(), first.id())), "queue follows acceptance order");
        check(!invoker.execute(new AcceptOrder("Boustan", String.valueOf(first.id()))).errors().isEmpty(), "accept cannot repeat");
        Order third = placed(repository, "Boustan");
        String thirdId = String.valueOf(third.id());
        check(invoker.execute(new RejectOrder("", "bad", " ")).errors().size() == 3, "all request errors are reported");
        check(!invoker.execute(new RejectOrder("Boustan", thirdId, null)).errors().isEmpty(), "reason is required");
        check(repository.findById(third.id()).state() == OrderState.PLACED, "invalid rejection stores nothing");
        var hidden = invoker.execute(new RejectOrder("Other", thirdId, "Unavailable"));
        check(hidden.errors().get(0).message().equals("Order was not found."), "other restaurant order is hidden");
        var rejected = invoker.execute(new RejectOrder("Boustan", thirdId, "  Kitchen is closed  "));
        check(rejected.order().state() == OrderState.REJECTED
                && rejected.order().rejectionReason().equals("Kitchen is closed"), "rejection stores trimmed reason");
        check(repository.findById(third.id()).equals(rejected.order()), "reason is saved in repository");
        check(!queue.orders("Boustan").contains(third.id()), "rejected order never enters queue");
        check(!invoker.execute(new AcceptOrder("Boustan", thirdId)).errors().isEmpty(), "rejected order is terminal");
        check(!third.transitionTo(OrderState.REJECTED).errors().isEmpty(), "domain rejects a missing reason too");
        Order race = placed(repository, "Race");
        try (var executor = Executors.newFixedThreadPool(2)) {
            executor.submit(() -> invoker.execute(new AcceptOrder("Race", String.valueOf(race.id()))));
            executor.submit(() -> invoker.execute(new RejectOrder("Race", String.valueOf(race.id()), "Unavailable")));
        }
        Order stored = repository.findById(race.id());
        check(stored.state() == OrderState.ACCEPTED || stored.state() == OrderState.REJECTED, "one racing action wins");
        check(queue.orders("Race").contains(race.id()) == (stored.state() == OrderState.ACCEPTED),
                "queue agrees with final state");
        System.out.println("AcceptRejectOrderTest passed");
    }

    private static Order placed(InMemoryOrderRepository repository, String restaurant) {
        Order order = new Order(repository.nextId(), "alice", restaurant,
                List.of(new OrderLine("Fries", 1, 499)), OrderState.PLACED);
        repository.save(order);
        return order;
    }

    private static void check(boolean condition, String label) {
        if (!condition) throw new AssertionError(label);
    }
}
