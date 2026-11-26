package application.delivery;

import domain.delivery.CourierProfile;
import domain.delivery.CourierState;

// Verifies that DLV consumers obtain seeded courier data through the application layer.
public final class CouriersTest {

    private CouriersTest() {}

    public static void main(String[] args) {
        check(Couriers.findAll().size() == 2, "two seeded courier profiles are available");
        CourierProfile robin = Couriers.findByAccountEmail("courier@demo.example");
        check(robin != null, "seeded courier is retrievable by account email");
        check(robin.courierId().equals("courier@demo.example"), "the account email is the stable courier ID");
        check(robin.location().latitude() == 45.4958 && robin.location().longitude() == -73.5792,
                "seeded location is available through the application layer");
        check(robin.state() == CourierState.IDLE, "seeded state is available through the application layer");
        Couriers.Result moved = Couriers.updateLocation(robin.courierId(), 45.5017, -73.5673);
        check(moved.errors().isEmpty() && moved.courier().courierId().equals(robin.courierId()),
                "location updates preserve the courier ID");
        check(moved.courier().location().longitude() == -73.5673, "negative longitude and decimal precision are preserved");
        check(!Couriers.updateLocation(robin.courierId(), 90.0001, -73.5).errors().isEmpty(),
                "latitude outside the geographic range is rejected");
        check(!Couriers.updateLocation(robin.courierId(), 45.5, 180.0001).errors().isEmpty(),
                "longitude outside the geographic range is rejected");
        check(!Couriers.updateLocation(robin.courierId(), Double.NaN, -73.5).errors().isEmpty(),
                "non-finite coordinates are rejected");
        check(!Couriers.updateLocation(robin.courierId(), 45.5, Double.POSITIVE_INFINITY).errors().isEmpty(),
                "infinite coordinates are rejected");
        check(Couriers.updateLocation(robin.courierId(), -90, -180).errors().isEmpty()
                        && Couriers.updateLocation(robin.courierId(), 90, 180).errors().isEmpty(),
                "inclusive geographic boundaries are accepted");
        check(Couriers.findByAccountEmail("missing@demo.example") == null, "unknown courier is not found");

        System.out.println("CouriersTest passed");
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
