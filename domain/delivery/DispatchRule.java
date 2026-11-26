package domain.delivery;

import domain.common.Location;

import java.util.List;

public final class DispatchRule {

    private DispatchRule() {}

    public static CourierProfile nearest(List<CourierProfile> idleCouriers, Location pickup) {
        CourierProfile nearest = null;
        double nearestDistance = 0;
        for (CourierProfile courier : idleCouriers) {
            double distance = distance(courier.location(), pickup);
            boolean closer = nearest == null || distance < nearestDistance;
            boolean tieWithLowerId = nearest != null && distance == nearestDistance
                    && courier.courierId().compareTo(nearest.courierId()) < 0;
            if (closer || tieWithLowerId) {
                nearest = courier;
                nearestDistance = distance;
            }
        }
        return nearest;
    }

    private static double distance(Location courier, Location pickup) {
        if (pickup == null) {
            return 0;
        }
        return Math.hypot(courier.latitude() - pickup.latitude(), courier.longitude() - pickup.longitude());
    }
}
