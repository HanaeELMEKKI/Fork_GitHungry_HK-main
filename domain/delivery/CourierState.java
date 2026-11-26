package domain.delivery;

// The courier lifecycle.  The permitted state changes are kept here, in the domain.
public enum CourierState {
    OFFLINE, IDLE, ASSIGNED, CARRYING;

    public boolean canTransitionTo(CourierState target) {
        if (target == null) return false;
        return switch (this) {
            case OFFLINE -> target == IDLE;
            case IDLE -> target == OFFLINE || target == ASSIGNED;
            case ASSIGNED -> target == OFFLINE || target == IDLE || target == CARRYING;
            case CARRYING -> target == IDLE;
        };
    }
}
