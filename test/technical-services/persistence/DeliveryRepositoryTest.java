package technicalservices.persistence;

import domain.common.Location;
import domain.delivery.Assignment;
import domain.delivery.CompletedDelivery;
import domain.delivery.CourierProfile;
import domain.delivery.CourierState;
import domain.delivery.DispatchQueueEntry;
import domain.delivery.HandoffRecord;
import domain.order.Order;
import domain.order.OrderLine;
import domain.order.OrderState;

import java.time.Instant;
import java.util.List;

// Run from the repository root: python test/run_tests.py
public final class DeliveryRepositoryTest {
    private static final Instant PICKUP_TIME = Instant.parse("2026-11-09T12:00:00Z");
    private static final Instant DELIVERY_TIME = PICKUP_TIME.plusSeconds(600);

    private DeliveryRepositoryTest() {}

    public static void main(String[] args) {
        storesAssignments();
        preservesAssignmentReplacementContract();
        storesQueueInInsertionOrder();
        retainsCompletedDeliveries();
        storesHandoffs();
        rejectsInvalidRecords();
        clearsAllCollectionsAndCanBeReused();
        handoffsDoNotChangeLifecycleState();
        sharedDatabaseResetsDeliveryStorage();
        System.out.println("DeliveryRepositoryTest passed");
    }

    private static void storesAssignments() {
        DeliveryRepository repository = new InMemoryDeliveryRepository();
        Assignment first = new Assignment("courier-one", 1);
        Assignment second = new Assignment("courier-two", 2);
        repository.saveAssignment(first);
        repository.saveAssignment(second);
        check(first.equals(repository.assignmentForCourier("courier-one")), "find by courier");
        check(first.equals(repository.assignmentForOrder(1)), "find by order");
        check(repository.assignmentForCourier("unknown") == null && repository.assignmentForOrder(99) == null,
                "unknown assignments are absent");
        List<Assignment> snapshot = repository.findAssignments();
        check(snapshot.equals(List.of(first, second)), "all stored assignments are returned");
        expect(UnsupportedOperationException.class, snapshot::clear);
        check(!repository.removeAssignmentForOrder(99), "unknown removal changes nothing");
        check(repository.findAssignments().equals(snapshot), "reads and unknown removal preserve assignments");
        repository.saveAssignment(first);
        check(repository.findAssignments().size() == 2, "repeat assignment does not duplicate entries");
        check(repository.removeAssignmentForOrder(1), "existing assignment removed");
        check(repository.assignmentForOrder(1) == null && repository.assignmentForCourier("courier-one") == null,
                "removed assignment is absent from both lookups");
        check(repository.findAssignments().equals(List.of(second)), "unrelated assignment is preserved");
        check(snapshot.equals(List.of(first, second)), "earlier assignment snapshot is unchanged");
    }

    private static void preservesAssignmentReplacementContract() {
        DeliveryRepository repository = new InMemoryDeliveryRepository();
        repository.saveAssignment(new Assignment("courier-one", 1));
        repository.saveAssignment(new Assignment("courier-two", 2));
        Assignment unrelated = new Assignment("courier-three", 3);
        repository.saveAssignment(unrelated);
        Assignment replacement = new Assignment("courier-two", 1);
        repository.saveAssignment(replacement);
        check(repository.findAssignments().equals(List.of(unrelated, replacement)),
                "legacy replacement removes both matching order and matching courier assignments");
        check(repository.assignmentForCourier("courier-one") == null && repository.assignmentForOrder(2) == null,
                "legacy contract can discard another order; Task.41 must coordinate this explicitly");
        check(repository.assignmentForOrder(1).equals(replacement)
                && repository.assignmentForCourier("courier-two").equals(replacement),
                "no order or courier has duplicate active assignments");
    }

    private static void storesQueueInInsertionOrder() {
        DeliveryRepository repository = new InMemoryDeliveryRepository();
        expect(NullPointerException.class, () -> repository.enqueue(null));
        check(repository.findDispatchQueue().isEmpty(), "null enqueue leaves an empty queue unchanged");
        DispatchQueueEntry first = new DispatchQueueEntry(3, "restaurant-one", "QUEUED");
        DispatchQueueEntry second = new DispatchQueueEntry(1, "restaurant-two", "WAITING");
        repository.enqueue(first);
        repository.enqueue(second);
        List<DispatchQueueEntry> snapshot = repository.findDispatchQueue();
        check(snapshot.equals(List.of(first, second)), "queue preserves insertion order and all fields");
        expect(UnsupportedOperationException.class, snapshot::clear);
        expect(IllegalArgumentException.class, () -> repository.enqueue(first));
        expect(IllegalArgumentException.class,
                () -> repository.enqueue(new DispatchQueueEntry(3, "other", "WAITING")));
        check(!repository.removeFromDispatchQueue(99), "unknown queue removal returns false");
        repository.saveAssignment(new Assignment("courier-one", 3));
        check(repository.findDispatchQueue().equals(snapshot), "reads, duplicates and assignments leave queue intact");
        check(repository.removeFromDispatchQueue(3), "queued entry removed");
        check(repository.findDispatchQueue().equals(List.of(second)), "other queued entry remains");
        check(repository.assignmentForOrder(3) != null, "queue removal preserves assignment");
        check(snapshot.equals(List.of(first, second)), "earlier queue snapshot is unchanged");
    }

    private static void retainsCompletedDeliveries() {
        DeliveryRepository repository = new InMemoryDeliveryRepository();
        CompletedDelivery first = new CompletedDelivery(1, "courier-one");
        CompletedDelivery second = new CompletedDelivery(2, "courier-two");
        repository.saveAssignment(new Assignment(first.courierId(), first.orderId()));
        repository.saveCompletedDelivery(first);
        List<CompletedDelivery> snapshot = repository.findCompletedDeliveries();
        expect(UnsupportedOperationException.class, snapshot::clear);
        repository.removeAssignmentForOrder(1);
        repository.saveCompletedDelivery(new CompletedDelivery(1, "courier-one"));
        check(repository.findCompletedDeliveries().equals(List.of(first)), "completion survives removal without duplicates");
        expect(IllegalArgumentException.class,
                () -> repository.saveCompletedDelivery(new CompletedDelivery(1, "other-courier")));
        repository.saveCompletedDelivery(second);
        check(repository.findCompletedDeliveries().equals(List.of(first, second)),
                "conflict preserves original courier and different orders remain stored");
        check(snapshot.equals(List.of(first)), "earlier completed snapshot is unchanged");
    }

    private static void storesHandoffs() {
        DeliveryRepository repository = new InMemoryDeliveryRepository();
        HandoffRecord pickup = new HandoffRecord(1, "courier-one", HandoffRecord.Type.PICKUP, PICKUP_TIME);
        HandoffRecord delivery = new HandoffRecord(1, "courier-one", HandoffRecord.Type.DELIVERY, DELIVERY_TIME);
        HandoffRecord other = new HandoffRecord(2, "courier-two", HandoffRecord.Type.PICKUP, DELIVERY_TIME);
        repository.saveHandoff(pickup);
        List<HandoffRecord> snapshot = repository.findAllHandoffs();
        List<HandoffRecord> orderSnapshot = repository.findHandoffsForOrder(1);
        expect(UnsupportedOperationException.class, snapshot::clear);
        expect(UnsupportedOperationException.class, orderSnapshot::clear);
        repository.saveHandoff(delivery);
        repository.saveHandoff(other);
        repository.saveHandoff(new HandoffRecord(1, "courier-one", HandoffRecord.Type.PICKUP, PICKUP_TIME));
        expect(IllegalArgumentException.class, () -> repository.saveHandoff(
                new HandoffRecord(1, "other-courier", HandoffRecord.Type.PICKUP, PICKUP_TIME)));
        expect(IllegalArgumentException.class, () -> repository.saveHandoff(
                new HandoffRecord(1, "courier-one", HandoffRecord.Type.PICKUP, DELIVERY_TIME)));
        check(repository.findHandoffsForOrder(1).equals(List.of(pickup, delivery)),
                "both handoffs retain their exact order id, courier, type and timestamp");
        check(repository.findHandoffsForOrder(2).equals(List.of(other)), "orders are separate");
        check(repository.findHandoffsForOrder(99).isEmpty(), "unknown order has no handoffs");
        check(repository.findAllHandoffs().equals(List.of(pickup, delivery, other)),
                "reads and rejected conflicts preserve all records in insertion order");
        check(snapshot.equals(List.of(pickup)) && orderSnapshot.equals(snapshot), "handoff snapshots remain unchanged");
    }

    private static void rejectsInvalidRecords() {
        DeliveryRepository repository = new InMemoryDeliveryRepository();
        for (long id : new long[] {0, -1}) {
            expect(IllegalArgumentException.class, () -> new Assignment("courier", id));
            expect(IllegalArgumentException.class, () -> new CompletedDelivery(id, "courier"));
            expect(IllegalArgumentException.class, () -> new DispatchQueueEntry(id, "restaurant", "QUEUED"));
            expect(IllegalArgumentException.class,
                    () -> new HandoffRecord(id, "courier", HandoffRecord.Type.PICKUP, PICKUP_TIME));
        }
        for (String courier : new String[] {null, "", " \t"}) {
            expect(IllegalArgumentException.class, () -> new Assignment(courier, 1));
            expect(IllegalArgumentException.class, () -> new CompletedDelivery(1, courier));
            expect(IllegalArgumentException.class,
                    () -> new HandoffRecord(1, courier, HandoffRecord.Type.PICKUP, PICKUP_TIME));
        }
        expect(NullPointerException.class, () -> new HandoffRecord(1, "courier", null, PICKUP_TIME));
        expect(NullPointerException.class, () -> new HandoffRecord(1, "courier", HandoffRecord.Type.PICKUP, null));
        expect(NullPointerException.class, () -> repository.saveHandoff(null));
        expect(NullPointerException.class, () -> repository.saveCompletedDelivery(null));
        check(repository.findAllHandoffs().isEmpty() && repository.findCompletedDeliveries().isEmpty(),
                "invalid saves leave storage empty");
    }

    private static void populate(DeliveryRepository repository) {
        repository.saveAssignment(new Assignment("courier", 1));
        repository.enqueue(new DispatchQueueEntry(1, "restaurant", "QUEUED"));
        repository.saveCompletedDelivery(new CompletedDelivery(1, "courier"));
        repository.saveHandoff(new HandoffRecord(1, "courier", HandoffRecord.Type.PICKUP, PICKUP_TIME));
        repository.saveHandoff(new HandoffRecord(1, "courier", HandoffRecord.Type.DELIVERY, DELIVERY_TIME));
    }

    private static void checkEmpty(DeliveryRepository repository) {
        check(repository.findAssignments().isEmpty() && repository.assignmentForOrder(1) == null
                && repository.assignmentForCourier("courier") == null, "assignments cleared");
        check(repository.findDispatchQueue().isEmpty(), "queue cleared");
        check(repository.findCompletedDeliveries().isEmpty(), "completed deliveries cleared");
        check(repository.findAllHandoffs().isEmpty() && repository.findHandoffsForOrder(1).isEmpty(),
                "pickup and delivery handoffs cleared");
    }

    private static void clearsAllCollectionsAndCanBeReused() {
        DeliveryRepository repository = new InMemoryDeliveryRepository();
        populate(repository);
        check(repository.findAssignments().size() == 1 && repository.findDispatchQueue().size() == 1
                && repository.findCompletedDeliveries().size() == 1 && repository.findAllHandoffs().size() == 2,
                "all collections coexist independently");
        repository.clear();
        checkEmpty(repository);
        populate(repository);
        check(repository.findHandoffsForOrder(1).size() == 2 && repository.assignmentForOrder(1) != null
                && repository.findDispatchQueue().size() == 1 && repository.findCompletedDeliveries().size() == 1,
                "all collections remain usable after clear");
        repository.clear();
        repository.clear();
        checkEmpty(repository);
    }

    private static void handoffsDoNotChangeLifecycleState() {
        InMemoryOrderRepository orders = new InMemoryOrderRepository();
        InMemoryCourierRepository couriers = new InMemoryCourierRepository();
        Order order = new Order(1, "test-customer", "test-restaurant",
                List.of(new OrderLine("Soup", 1, 500)), OrderState.READY);
        CourierProfile courier = new CourierProfile("test-courier", new Location(45, -73), CourierState.IDLE);
        orders.save(order);
        check(couriers.add(courier), "isolated courier stored");
        DeliveryRepository repository = new InMemoryDeliveryRepository();
        repository.saveHandoff(new HandoffRecord(1, courier.courierId(), HandoffRecord.Type.DELIVERY, DELIVERY_TIME));
        check(orders.findById(1).equals(order) && couriers.findByAccountEmail(courier.courierId()).equals(courier),
                "storage neither validates lifecycle nor changes order or courier state");
        check(repository.findAssignments().isEmpty() && repository.findCompletedDeliveries().isEmpty(),
                "handoff storage creates no assignment or completion");
    }

    // One integration check; MainMethodTests runs this class with an isolated Database class loader.
    private static void sharedDatabaseResetsDeliveryStorage() {
        Database database = Database.getInstance();
        DeliveryRepository repository = database.deliveries();
        try {
            populate(repository);
            check(Database.getInstance().deliveries().findAllHandoffs().size() == 2, "shared database exposes handoffs");
            database.reset();
            check(database.deliveries() == repository, "reset retains the original delivery repository");
            checkEmpty(repository);
            populate(repository);
            check(repository.findAllHandoffs().size() == 2, "shared repository remains usable after reset");
        } finally {
            database.reset();
        }
    }

    private static void expect(Class<? extends RuntimeException> type, Runnable action) {
        try {
            action.run();
        } catch (RuntimeException exception) {
            if (type.isInstance(exception)) return;
            throw new AssertionError("Expected " + type.getSimpleName() + ", got " + exception, exception);
        }
        throw new AssertionError("Expected " + type.getSimpleName());
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
