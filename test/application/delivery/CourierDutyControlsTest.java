package application.delivery;

import domain.common.StateTransition;
import domain.common.Location;
import domain.delivery.CourierProfile;
import domain.delivery.CourierState;
import technicalservices.persistence.CourierRepository;
import technicalservices.persistence.Database;

import java.util.List;

// Exercises the actual application methods without leaving the shared courier store changed.
public final class CourierDutyControlsTest {

    private static final String EMAIL = "duty-test@example.com";
    private static final String OTHER_EMAIL = "other-duty-test@example.com";

    private CourierDutyControlsTest() {}

    public static void main(String[] args) {
        Database database = Database.getInstance();
        CourierRepository repository = Couriers.repository();
        List<CourierProfile> originalCouriers = repository.findAll();
        var originalRestaurants = database.restaurants().findAll();
        var originalOrders = originalRestaurants.stream()
                .flatMap(restaurant -> database.orders().findByRestaurant(restaurant.name()).stream()).toList();
        var originalAssignments = database.deliveries().findAssignments();
        var originalQueue = database.deliveries().findDispatchQueue();
        var originalCompleted = database.deliveries().findCompletedDeliveries();
        var originalDispatchQueue = database.dispatchQueue().orderIds();
        var originalBilling = database.billing().findAll();

        try {
            check(repository == database.couriers(), "duty controls use the shared courier repository");
            checkSuccessfulChanges(repository);
            checkRejectedChanges(repository);
            checkUnknownCouriers(repository);

            check(database.restaurants().findAll().equals(originalRestaurants), "restaurants are unchanged");
            check(originalRestaurants.stream()
                    .flatMap(restaurant -> database.orders().findByRestaurant(restaurant.name()).stream())
                    .toList().equals(originalOrders), "orders and their event histories are unchanged");
            check(database.deliveries().findAssignments().equals(originalAssignments), "assignments are unchanged");
            check(database.deliveries().findDispatchQueue().equals(originalQueue), "stored dispatch queue is unchanged");
            check(database.deliveries().findCompletedDeliveries().equals(originalCompleted), "deliveries are unchanged");
            check(database.dispatchQueue().orderIds().equals(originalDispatchQueue), "dispatch queue is unchanged");
            check(database.billing().findAll().equals(originalBilling), "billing records are unchanged");
        } finally {
            repository.clear();
            for (CourierProfile courier : originalCouriers) {
                check(repository.add(courier), "original courier can be restored");
            }
        }
        check(repository.findAll().equals(originalCouriers), "original profiles and histories are restored");
        System.out.println("CourierDutyControlsTest passed");
    }

    private static void checkSuccessfulChanges(CourierRepository repository) {
        CourierProfile offline = fixture(repository, CourierState.OFFLINE);
        CourierProfile other = repository.findByAccountEmail(OTHER_EMAIL);

        Couriers.Result onDuty = Couriers.goOnDuty(EMAIL);
        CourierProfile idle = successful(onDuty, offline, CourierState.IDLE, repository);
        check(repository.findByAccountEmail(OTHER_EMAIL).equals(other), "going on duty does not change another courier");
        check(offline.history().isEmpty(), "previous immutable snapshot is unchanged");

        // A repeated request must not create another event or a new assignment.
        List<CourierProfile> beforeRepeat = repository.findAll();
        denied(Couriers.goOnDuty(EMAIL), beforeRepeat, repository);
        Couriers.Result offDuty = Couriers.goOffDuty(EMAIL);
        CourierProfile updated = successful(offDuty, idle, CourierState.OFFLINE, repository);
        check(!updated.history().get(0).eventId().equals(updated.history().get(1).eventId()),
                "each successful transition has its own event ID");
        check(repository.findByAccountEmail(OTHER_EMAIL).equals(other), "going off duty does not change another courier");
        beforeRepeat = repository.findAll();
        denied(Couriers.goOffDuty(EMAIL), beforeRepeat, repository);
    }

    private static void checkRejectedChanges(CourierRepository repository) {
        // Covers both duty operations in every state. Setup uses the existing domain transitions.
        for (CourierState state : CourierState.values()) {
            fixture(repository, state);
            List<CourierProfile> before = repository.findAll();
            if (state != CourierState.OFFLINE) {
                denied(Couriers.goOnDuty(EMAIL), before, repository);
            }
            if (state == CourierState.ASSIGNED) {
                Couriers.Result result = Couriers.goOffDuty(EMAIL);
                check(result.errors().isEmpty() && result.courier().state() == CourierState.OFFLINE,
                        "an assigned courier may go off duty");
                check(result.courier().assignedOrderId().equals(71L) && result.courier().isStalledFor(71),
                        "going off duty preserves the stalled assignment");
            } else if (state != CourierState.IDLE) {
                denied(Couriers.goOffDuty(EMAIL), before, repository);
            }
            if (state == CourierState.ASSIGNED || state == CourierState.CARRYING) {
                check(repository.findByAccountEmail(EMAIL).assignedOrderId().equals(71L),
                        "duty requests preserve the active assignment");
                check(!repository.findByAccountEmail(EMAIL).assign(72).errors().isEmpty(),
                        "rejected duty requests do not make an active courier eligible for a second assignment");
            }
        }
    }

    private static void checkUnknownCouriers(CourierRepository repository) {
        fixture(repository, CourierState.OFFLINE);
        for (String email : new String[]{null, "", "   ", "missing@example.com"}) {
            List<CourierProfile> before = repository.findAll();
            denied(Couriers.goOnDuty(email), before, repository);
            denied(Couriers.goOffDuty(email), before, repository);
        }
    }

    private static CourierProfile fixture(CourierRepository repository, CourierState state) {
        repository.clear();
        CourierProfile courier = new CourierProfile(EMAIL, new Location(12, 34), CourierState.OFFLINE);
        check(repository.add(courier), "test courier is stored");
        check(repository.add(new CourierProfile(OTHER_EMAIL, new Location(56, 78), CourierState.IDLE)),
                "unrelated courier is stored");
        if (state != CourierState.OFFLINE) courier = setupTransition(repository, courier, courier.goOnDuty());
        if (state == CourierState.ASSIGNED || state == CourierState.CARRYING) {
            courier = setupTransition(repository, courier, courier.assign(71));
        }
        if (state == CourierState.CARRYING) courier = setupTransition(repository, courier, courier.confirmPickup(71));
        return courier;
    }

    private static CourierProfile setupTransition(CourierRepository repository, CourierProfile before,
                                                   CourierProfile.Transition transition) {
        check(transition.errors().isEmpty(), "test setup follows a valid courier transition");
        check(repository.replace(before, transition.courier()), "test setup is persisted");
        return repository.findByAccountEmail(EMAIL);
    }

    private static CourierProfile successful(Couriers.Result result, CourierProfile before, CourierState state,
                                             CourierRepository repository) {
        check(result.errors().isEmpty() && result.courier() != null, "valid duty request succeeds");
        CourierProfile updated = result.courier();
        check(updated.equals(repository.findByAccountEmail(EMAIL)), "returned profile is the stored snapshot");
        check(updated.state() == state, "stored courier has the requested duty state");
        check(updated.accountEmail().equals(before.accountEmail()), "courier identity is preserved");
        check(updated.location().equals(before.location()), "courier location is preserved");
        check(updated.assignedOrderId() == null, "duty changes do not create an assignment");
        check(updated.history().size() == before.history().size() + 1, "success records exactly one event");
        check(updated.history().subList(0, before.history().size()).equals(before.history()), "previous events are preserved");
        StateTransition event = updated.history().get(updated.history().size() - 1);
        check(event.fromState().equals(before.state().name()) && event.toState().equals(state.name()),
                "event records the actual state change");
        check(event.eventId() != null && event.occurredAt() != null, "event has an ID and timestamp");
        return updated;
    }

    private static void denied(Couriers.Result result, List<CourierProfile> before, CourierRepository repository) {
        check(result.courier() == null && !result.errors().isEmpty(), "invalid duty request returns an error");
        check(result.errors().stream().allMatch(error -> error.field() != null && !error.field().isBlank()
                && error.message() != null && !error.message().isBlank()), "errors identify the problem");
        check(repository.findAll().equals(before), "failure preserves all profiles, assignments and event histories");
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
