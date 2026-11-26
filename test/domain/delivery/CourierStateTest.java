package domain.delivery;

import domain.common.Location;

public final class CourierStateTest {
    private CourierStateTest() {}

    public static void main(String[] args) {
        CourierProfile offline = new CourierProfile("courier@example.com", new Location(45.50, -73.57), CourierState.OFFLINE);
        CourierProfile idle = required(offline.goOnDuty()).courier();
        CourierProfile assigned = required(idle.assign(12)).courier();
        CourierProfile relocated = assigned.withLocation(new Location(45.51, -73.58));
        check(relocated.courierId().equals(assigned.courierId()) && relocated.assignedOrderId().equals(12L),
                "location changes preserve courier identity and assignment");
        CourierProfile carrying = required(assigned.confirmPickup(12)).courier();
        CourierProfile delivered = required(carrying.confirmDelivery(12)).courier();

        check(delivered.state() == CourierState.IDLE && delivered.assignedOrderId() == null,
                "delivery returns courier to idle");
        check(!offline.assign(12).errors().isEmpty(), "offline courier cannot be assigned");
        check(!idle.confirmPickup(12).errors().isEmpty(), "idle courier cannot pick up");
        CourierProfile stalled = required(assigned.goOffDuty()).courier();
        check(stalled.state() == CourierState.OFFLINE && stalled.assignedOrderId().equals(12L)
                        && stalled.isStalledFor(12),
                "assigned courier can go offline while retaining the stalled assignment");
        check(!stalled.goOnDuty().errors().isEmpty(), "stalled courier cannot discard the assignment by going online");
        check(required(stalled.releaseStalledAssignment(12)).courier().state() == CourierState.OFFLINE,
                "reassignment releases the order without changing the original courier state");
        check(!carrying.goOffDuty().errors().isEmpty(), "carrying courier cannot go offline");
        check(!carrying.assign(13).errors().isEmpty(), "carrying courier cannot receive another assignment");
        check(required(assigned.releaseAssignment(12)).courier().state() == CourierState.IDLE,
                "release returns courier to idle");
        System.out.println("CourierStateTest passed");
    }

    private static CourierProfile.Transition required(CourierProfile.Transition transition) {
        if (!transition.errors().isEmpty()) throw new AssertionError(transition.errors());
        return transition;
    }
    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
