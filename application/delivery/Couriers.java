package application.delivery;

import domain.delivery.CourierProfile;
import domain.delivery.CourierError;
import domain.common.Location;
import domain.order.OrderState;
import technicalservices.persistence.CourierRepository;
import technicalservices.persistence.Database;

import java.util.List;

// Application-level access point for courier profile data used by delivery workflows and dashboards.
public final class Couriers {

    private Couriers() {}

    public static CourierProfile findByAccountEmail(String accountEmail) {
        return Database.getInstance().couriers().findByAccountEmail(accountEmail);
    }

    public static List<CourierProfile> findAll() {
        return Database.getInstance().couriers().findAll();
    }

    public static CourierRepository repository() {
        return Database.getInstance().couriers();
    }

    public record Result(CourierProfile courier, List<CourierError> errors) {}

    public static Result goOnDuty(String accountEmail) {
        Result result = dutyChange(accountEmail, true);
        if (result.errors().isEmpty()) {
            AutomaticDispatch.shared().retryQueue();
        }
        return result;
    }
    public static Result goOffDuty(String accountEmail) {
        synchronized (Database.getInstance().orders()) {
            if (Database.getInstance().courierOffers().orderFor(accountEmail) != null) {
                RespondToOffer.shared().decline(accountEmail);
                return new Result(findByAccountEmail(accountEmail), List.of());
            }
            return dutyChange(accountEmail, false);
        }
    }

    public static Result updateLocation(String courierId, double latitude, double longitude) {
        synchronized (repository()) {
            CourierProfile courier = findByAccountEmail(courierId);
            if (courier == null) return missing();
            final Location location;
            try {
                location = new Location(latitude, longitude);
            } catch (IllegalArgumentException error) {
                return fail("location", error.getMessage());
            }
            CourierProfile replacement = courier.withLocation(location);
            if (!repository().replace(courier, replacement)) return fail("state", "Courier changed. Try again.");
            return new Result(findByAccountEmail(courier.courierId()), List.of());
        }
    }

    public static Result assign(String accountEmail, long orderId) {
        synchronized (repository()) {
            CourierProfile courier = findByAccountEmail(accountEmail);
            if (courier == null) return missing();
            if (Database.getInstance().orders().findById(orderId) == null) return fail("order-id", "Order was not found.");
            if (Database.getInstance().orders().findById(orderId).state() != OrderState.READY) {
                return fail("order-id", "Only ready orders can be assigned.");
            }
            return store(courier, courier.assign(orderId));
        }
    }

    public static Result confirmPickup(String accountEmail, long orderId) {
        return assignmentChange(accountEmail, orderId, 0);
    }
    public static Result confirmDelivery(String accountEmail, long orderId) {
        return assignmentChange(accountEmail, orderId, 1);
    }
    public static Result releaseAssignment(String accountEmail, long orderId) {
        return assignmentChange(accountEmail, orderId, 2);
    }

    private static Result dutyChange(String accountEmail, boolean onDuty) {
        synchronized (repository()) {
            CourierProfile courier = findByAccountEmail(accountEmail);
            if (courier == null) return missing();
            return store(courier, onDuty ? courier.goOnDuty() : courier.goOffDuty());
        }
    }

    private static Result assignmentChange(String accountEmail, long orderId, int change) {
        synchronized (repository()) {
            CourierProfile courier = findByAccountEmail(accountEmail);
            if (courier == null) return missing();
            CourierProfile.Transition transition = switch (change) {
                case 0 -> courier.confirmPickup(orderId);
                case 1 -> courier.confirmDelivery(orderId);
                default -> courier.releaseAssignment(orderId);
            };
            return store(courier, transition);
        }
    }

    private static Result store(CourierProfile before, CourierProfile.Transition transition) {
        if (!transition.errors().isEmpty()) return new Result(null, transition.errors());
        if (!repository().replace(before, transition.courier())) return fail("state", "Courier changed. Try again.");
        return new Result(findByAccountEmail(before.accountEmail()), List.of());
    }
    private static Result missing() { return fail("courier", "Courier was not found."); }
    private static Result fail(String field, String message) { return new Result(null, List.of(new CourierError(field, message))); }
}
