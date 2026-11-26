package domain.delivery;

import domain.common.Location;

import java.util.List;

public final class DispatchRuleTest {
    private DispatchRuleTest() {}

    public static void main(String[] args) {
        Location restaurant = new Location(45.4971, -73.5789);
        CourierProfile far = courier("a@example.com", 45.5048, -73.5619);
        CourierProfile near = courier("z@example.com", 45.4958, -73.5792);
        CourierProfile tiedHigherId = courier("y@example.com", 45.4984, -73.5786);
        CourierProfile tiedLowerId = courier("b@example.com", 45.4984, -73.5786);

        check(DispatchRule.nearest(List.of(far, near), restaurant) == near,
                "the nearest courier is chosen even when another courier has a lower id");
        check(DispatchRule.nearest(List.of(tiedHigherId, tiedLowerId), restaurant) == tiedLowerId,
                "a tie in distance goes to the lowest courier id");
        check(DispatchRule.nearest(List.of(), restaurant) == null, "no idle courier means no choice");
        System.out.println("DispatchRuleTest passed");
    }

    private static CourierProfile courier(String email, double latitude, double longitude) {
        return new CourierProfile(email, new Location(latitude, longitude), CourierState.IDLE);
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
