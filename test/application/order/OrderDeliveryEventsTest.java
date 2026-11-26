package application.order;

import application.delivery.ConfirmDelivery;
import application.delivery.ConfirmPickup;
import application.delivery.AutomaticDispatch;
import application.pricing.FinalizeDeliveredOrder;
import domain.common.Location;
import domain.common.StateTransition;
import domain.delivery.CourierOffers;
import domain.delivery.CourierProfile;
import domain.delivery.CourierState;
import domain.delivery.DispatchQueue;
import domain.order.Order;
import domain.order.OrderLine;
import domain.order.OrderState;
import domain.pricing.FareCalculator;
import domain.pricing.PricingConfig;
import technicalservices.persistence.InMemoryBillingRepository;
import technicalservices.persistence.InMemoryCourierRepository;
import technicalservices.persistence.InMemoryDeliveryRepository;
import technicalservices.persistence.InMemoryOrderRepository;
import technicalservices.persistence.InMemoryRestaurantRepository;

import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

// Task.68: isolated repositories exercise persistence, pickup and the refund state, not an operator refund operation.
public final class OrderDeliveryEventsTest {
    private static final List<OrderLine> LINES = List.of(new OrderLine("Fries", 1, 499));
    private static final Map<OrderState, Set<OrderState>> LEGAL = Map.of(
            OrderState.PLACED, Set.of(OrderState.ACCEPTED, OrderState.REJECTED, OrderState.CANCELLED),
            OrderState.ACCEPTED, Set.of(OrderState.PREPARING),
            OrderState.PREPARING, Set.of(OrderState.READY),
            OrderState.READY, Set.of(OrderState.PICKED_UP),
            OrderState.PICKED_UP, Set.of(OrderState.DELIVERED),
            OrderState.DELIVERED, Set.of(OrderState.REFUNDED));

    private OrderDeliveryEventsTest() {}

    public static void main(String[] args) {
        repositoryValidatesEveryStatePair();
        fullLifecyclePreservesEventsAndCharge();
        pickupRejectsInvalidRequests();
        pickupRecordsOneEventPerRepository();
        deliveryRequiresPickedUpOrder();
        System.out.println("OrderDeliveryEventsTest passed");
    }

    private static void repositoryValidatesEveryStatePair() {
        for (OrderState from : OrderState.values()) {
            for (OrderState to : OrderState.values()) {
                var orders = new InMemoryOrderRepository();
                Order original = snapshot(orders.nextId(), from);
                orders.save(original);
                // Deliberately bypass transitionTo: persistence must independently enforce the state rules.
                Order replacement = snapshot(original.id(), to);
                if (LEGAL.getOrDefault(from, Set.of()).contains(to)) {
                    check(orders.replace(original, replacement), from + " -> " + to + " persists");
                    checkAppend(original, orders.findById(original.id()), to);
                } else {
                    refused(() -> orders.replace(original, replacement), from + " -> " + to + " is rejected");
                    check(orders.findById(original.id()).equals(original), "invalid replacement changes no state or event");
                }
            }
        }
    }

    private static void fullLifecyclePreservesEventsAndCharge() {
        var orders = new InMemoryOrderRepository();
        var billing = new InMemoryBillingRepository();
        Order placed = snapshot(orders.nextId(), OrderState.PLACED);
        orders.save(placed);
        Order other = snapshot(orders.nextId(), OrderState.PLACED);
        orders.save(other);
        Instant started = placed.history().get(0).occurredAt();
        Order current = placed;
        for (OrderState next : List.of(OrderState.ACCEPTED, OrderState.PREPARING, OrderState.READY,
                OrderState.PICKED_UP, OrderState.DELIVERED)) {
            Order.Transition transition = current.transitionTo(next);
            check(transition.errors().isEmpty(), "legal transition to " + next);
            check(transition.order().history().equals(current.history()), "validation alone generates no event");
            check(orders.replace(current, transition.order()), "valid transition persists");
            Order stored = orders.findById(current.id());
            checkAppend(current, stored, next);
            current = stored;
        }
        Order delivered = current;
        var pricing = pricing(orders, billing);
        var charge = pricing.finalizeOrder(delivered.id()).record();
        check(charge.ledgerEntry().stateTimes().equals(delivered.history()), "charge keeps the delivered history");

        Order.Transition refund = delivered.transitionTo(OrderState.REFUNDED);
        check(refund.errors().isEmpty() && orders.replace(delivered, refund.order()), "refund state persists");
        Order refunded = orders.findById(delivered.id());
        checkAppend(delivered, refunded, OrderState.REFUNDED);
        check(refunded.history().size() == 7, "full lifecycle has seven ordered events including placement");
        check(refunded.history().get(0).equals(placed.history().get(0)), "initial PLACED event survives");
        check(delivered.history().size() == 6 && placed.history().size() == 1, "earlier snapshots are immutable");
        check(!orders.replace(delivered, refund.order()), "stale refund retry fails");
        refused(() -> orders.replace(refunded, snapshot(refunded.id(), OrderState.REFUNDED)), "refund cannot repeat");
        for (OrderState target : OrderState.values()) {
            check(!refunded.transitionTo(target).errors().isEmpty(), "REFUNDED is terminal for " + target);
        }
        check(!refunded.transitionTo(null).errors().isEmpty(), "null target is rejected");
        check(orders.findById(refunded.id()).equals(refunded), "failed refund retries change no events");
        check(orders.findById(other.id()).equals(other), "another order's history is unchanged");
        check(billing.findByOrderId(refunded.id()).equals(charge) && billing.findAll().size() == 1,
                "refund state leaves the original charge intact");
        check(charge.ledgerEntry().orderState() == OrderState.DELIVERED
                && charge.ledgerEntry().timeOf(OrderState.REFUNDED) == null, "charge remains a historical delivery fact");
        check(billing.findAllRefunds().isEmpty(), "state support creates no financial refund entry");

        var ids = new HashSet<UUID>();
        Instant finished = Instant.now();
        for (Order order : List.of(refunded, other)) {
            String previousState = null;
            for (StateTransition event : order.history()) {
                check(event.eventId() != null && ids.add(event.eventId()), "event IDs are unique across orders");
                check(event.occurredAt() != null && !event.occurredAt().isBefore(started)
                        && !event.occurredAt().isAfter(finished), "each event has an occurrence timestamp");
                check(Objects.equals(event.fromState(), previousState), "history has no gaps or reordered states");
                previousState = event.toState();
            }
        }
        try {
            refunded.history().clear();
            throw new AssertionError("history must be immutable");
        } catch (UnsupportedOperationException expected) {
            check(orders.findById(refunded.id()).equals(refunded), "external mutation cannot alter stored history");
        }
    }

    private static void pickupRejectsInvalidRequests() {
        for (OrderState state : OrderState.values()) {
            if (state == OrderState.READY) continue;
            var orders = new InMemoryOrderRepository();
            var couriers = new InMemoryCourierRepository();
            Order order = snapshot(orders.nextId(), state);
            orders.save(order);
            CourierProfile courier = courier(CourierState.ASSIGNED, order.id());
            couriers.add(courier);
            check(!new ConfirmPickup(orders, couriers, new InMemoryDeliveryRepository()).confirm(courier.accountEmail(), order.id()).confirmed(),
                    "pickup is refused for " + state);
            unchanged(orders, couriers, order, courier);
        }
        for (CourierState state : CourierState.values()) {
            if (state == CourierState.ASSIGNED) continue;
            var orders = new InMemoryOrderRepository();
            var couriers = new InMemoryCourierRepository();
            Order order = snapshot(orders.nextId(), OrderState.READY);
            orders.save(order);
            CourierProfile courier = courier(state, state == CourierState.CARRYING ? order.id() : null);
            couriers.add(courier);
            check(!new ConfirmPickup(orders, couriers, new InMemoryDeliveryRepository()).confirm(courier.accountEmail(), order.id()).confirmed(),
                    "pickup is refused for courier " + state);
            unchanged(orders, couriers, order, courier);
        }
    }

    private static void pickupRecordsOneEventPerRepository() {
        var orders = new InMemoryOrderRepository();
        var couriers = new InMemoryCourierRepository();
        Order order = snapshot(orders.nextId(), OrderState.READY);
        orders.save(order);
        CourierProfile assigned = courier(CourierState.ASSIGNED, order.id());
        couriers.add(assigned);
        var pickup = new ConfirmPickup(orders, couriers, new InMemoryDeliveryRepository());
        check(!pickup.confirm("wrong@example.com", order.id()).confirmed(), "another courier cannot pick up");
        check(!pickup.confirm(assigned.accountEmail(), order.id() + 1).confirmed(), "missing or unassigned order is refused");
        unchanged(orders, couriers, order, assigned);
        check(pickup.confirm(assigned.accountEmail(), order.id()).confirmed(), "valid pickup succeeds");
        Order pickedUp = orders.findById(order.id());
        checkAppend(order, pickedUp, OrderState.PICKED_UP);
        CourierProfile carrying = couriers.findByAccountEmail(assigned.accountEmail());
        check(carrying.state() == CourierState.CARRYING && carrying.history().size() == 1,
                "courier transitions to carrying with exactly one event");
        StateTransition event = carrying.history().get(0);
        check(event.fromState().equals("ASSIGNED") && event.toState().equals("CARRYING")
                && event.occurredAt() != null && !event.eventId().equals(pickedUp.history().get(1).eventId()),
                "courier keeps its own pickup event");
        check(!pickup.confirm(assigned.accountEmail(), order.id()).confirmed(), "repeated pickup fails");
        unchanged(orders, couriers, pickedUp, carrying);
    }

    private static void deliveryRequiresPickedUpOrder() {
        var orders = new InMemoryOrderRepository();
        var couriers = new InMemoryCourierRepository();
        var billing = new InMemoryBillingRepository();
        var deliveries = new InMemoryDeliveryRepository();
        Order ready = snapshot(orders.nextId(), OrderState.READY);
        orders.save(ready);
        // Even a carrying courier cannot bypass the order's missing pickup transition.
        CourierProfile carrying = courier(CourierState.CARRYING, ready.id());
        couriers.add(carrying);
        var delivery = new ConfirmDelivery(orders, couriers, deliveries, pricing(orders, billing),
                new AutomaticDispatch(orders, couriers, new DispatchQueue(),
                        new InMemoryRestaurantRepository(), new CourierOffers()));
        check(!delivery.confirm(carrying.accountEmail(), ready.id()).confirmed(), "READY cannot skip pickup at delivery");
        unchanged(orders, couriers, ready, carrying);
        check(billing.findAll().isEmpty() && deliveries.findCompletedDeliveries().isEmpty()
                && deliveries.findHandoffsForOrder(ready.id()).isEmpty(), "invalid delivery has no side effects");
    }

    private static Order snapshot(long id, OrderState state) {
        return new Order(id, "customer@example.com", "Test Kitchen", LINES, state,
                state == OrderState.REJECTED ? "Unavailable" : "",
                List.of(StateTransition.create(null, state.name())));
    }

    private static CourierProfile courier(CourierState state, Long orderId) {
        return new CourierProfile("courier@example.com", new Location(45.50, -73.57), state, orderId, List.of());
    }

    private static FinalizeDeliveredOrder pricing(InMemoryOrderRepository orders, InMemoryBillingRepository billing) {
        return new FinalizeDeliveredOrder(orders, billing,
                order -> FareCalculator.from(new PricingConfig(399, 200, 1500, 250)).price(order.lines()));
    }

    private static void checkAppend(Order before, Order after, OrderState target) {
        check(after.state() == target && after.history().size() == before.history().size() + 1,
                "persisted transition adds exactly one event");
        check(after.history().subList(0, before.history().size()).equals(before.history()),
                "previous event IDs and timestamps are preserved, even if replacement history differs");
        StateTransition event = after.history().get(after.history().size() - 1);
        check(event.fromState().equals(before.state().name()) && event.toState().equals(target.name()),
                "new event records the actual states");
    }

    private static void unchanged(InMemoryOrderRepository orders, InMemoryCourierRepository couriers,
                                  Order order, CourierProfile courier) {
        check(orders.findById(order.id()).equals(order), "order state and events are unchanged");
        check(couriers.findByAccountEmail(courier.accountEmail()).equals(courier), "courier state and events are unchanged");
    }

    private static void refused(Runnable action, String label) {
        try {
            action.run();
        } catch (IllegalArgumentException expected) {
            return;
        }
        throw new AssertionError(label);
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
