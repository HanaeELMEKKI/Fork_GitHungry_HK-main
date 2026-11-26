package domain.restaurant;

public enum RestaurantStatus {
    OPEN,
    PAUSED,
    CLOSED;

    // A closed restaurant can be reopened but not paused
    public boolean canChangeTo(RestaurantStatus target) {
        return !(this == CLOSED && target == PAUSED);
    }
}
