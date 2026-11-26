package application.order;

import domain.order.Order;
import domain.order.OrderLine;
import domain.order.OrderState;

import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

public final class OrderHistoryTest {

    private OrderHistoryTest() {}

    public static void main(String[] args) {
        Instant started = Instant.now();
        var repository = Orders.repository();
        var invoker = RestaurantOrderInvoker.shared();
        Order placed = place();
        checkHistory(placed, "PLACED");
        String id = String.valueOf(placed.id());
        check(!invoker.execute(new MarkReady("Boustan", id)).errors().isEmpty(), "skipped transition fails");
        check(repository.findById(placed.id()).equals(placed), "failed command leaves history unchanged");

        Order accepted = invoker.execute(new AcceptOrder("Boustan", id)).order();
        checkHistory(accepted, "PLACED", "ACCEPTED");
        check(accepted.history().get(0).equals(placed.history().get(0)), "earlier event IDs are preserved");
        Order preparing = invoker.execute(new StartPreparing("Boustan", id)).order();
        checkHistory(preparing, "PLACED", "ACCEPTED", "PREPARING");
        Order ready = invoker.execute(new MarkReady("Boustan", id)).order();
        checkHistory(ready, "PLACED", "ACCEPTED", "PREPARING", "READY");
        check(!invoker.execute(new MarkReady("Boustan", id)).errors().isEmpty(), "repeated transition fails");
        check(!repository.replace(placed, accepted), "stale update fails");
        check(repository.findById(ready.id()).equals(ready), "repeated and stale updates add no events");
        check(placed.history().size() == 1 && accepted.history().size() == 2,
                "earlier snapshots retain their original history");

        Order reject = place();
        String rejectId = String.valueOf(reject.id());
        check(!invoker.execute(new RejectOrder("Boustan", rejectId, "")).errors().isEmpty(),
                "rejection without a reason fails");
        check(repository.findById(reject.id()).equals(reject), "invalid rejection adds no event");
        Order rejected = invoker.execute(new RejectOrder("Boustan", rejectId, "Unavailable")).order();
        checkHistory(rejected, "PLACED", "REJECTED");

        Order cancel = place();
        Order cancelled = CancelOrder.cancel("alice", String.valueOf(cancel.id())).order();
        checkHistory(cancelled, "PLACED", "CANCELLED");
        check(!CancelOrder.cancel("alice", String.valueOf(cancel.id())).errors().isEmpty(), "repeated cancellation fails");
        check(repository.findById(cancel.id()).equals(cancelled), "repeated cancellation adds no event");

        Order direct = place();
        try {
            repository.replace(direct, new Order(direct.id(), direct.customerId(), direct.restaurantName(),
                    direct.lines(), OrderState.READY));
            throw new AssertionError("invalid repository transition was allowed");
        } catch (IllegalArgumentException expected) {
            check(repository.findById(direct.id()).equals(direct), "invalid repository update adds no event");
        }
        check(repository.replace(direct, new Order(direct.id(), direct.customerId(), direct.restaurantName(),
                direct.lines(), OrderState.CANCELLED)), "direct repository transition succeeds");
        Order stored = repository.findById(direct.id());
        checkHistory(stored, "PLACED", "CANCELLED");
        check(stored.history().get(0).equals(direct.history().get(0)), "replacement cannot erase previous history");

        var eventIds = new HashSet<UUID>();
        Instant finished = Instant.now();
        for (Order order : List.of(ready, rejected, cancelled, stored)) {
            for (var transition : order.history()) {
                check(transition.eventId() != null && eventIds.add(transition.eventId()), "event IDs are unique across orders");
                check(transition.occurredAt() != null && !transition.occurredAt().isBefore(started)
                        && !transition.occurredAt().isAfter(finished), "timestamps record when the events occurred");
            }
        }
        try {
            ready.history().clear();
            throw new AssertionError("history was mutable");
        } catch (UnsupportedOperationException expected) {
            check(repository.findById(ready.id()).history().size() == 4, "stored history cannot be modified externally");
        }
        System.out.println("OrderHistoryTest passed");
    }

    private static Order place() {
        var result = PlaceOrder.place("alice", "Boustan", List.of(new OrderLine("Fries", 1, 499)));
        check(result.errors().isEmpty(), "fixture order is placed");
        return result.order();
    }

    private static void checkHistory(Order order, String... states) {
        check(order != null && order.equals(Orders.repository().findById(order.id())), "caller receives the saved history");
        check(order.history().size() == states.length, "one event is recorded per successful state change");
        for (int i = 0; i < states.length; i++) {
            var transition = order.history().get(i);
            check(Objects.equals(transition.fromState(), i == 0 ? null : states[i - 1])
                    && transition.toState().equals(states[i]), "history follows the order lifecycle");
        }
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
