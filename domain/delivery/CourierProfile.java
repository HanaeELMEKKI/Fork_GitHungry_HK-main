package domain.delivery;

import domain.common.Location;
import domain.common.StateTransition;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

// Delivery information for one registered courier. The normalized REG account email is the stable courier ID.
// An active assignment is part of the same immutable snapshot as the courier state.
public record CourierProfile(String accountEmail, Location location, CourierState state,
                             Long assignedOrderId, List<StateTransition> history) {

    public CourierProfile(String accountEmail, Location location, CourierState state) {
        this(accountEmail, location, state, null, List.of());
    }

    public CourierProfile {
        if (accountEmail == null || accountEmail.isBlank()) {
            throw new IllegalArgumentException("Courier account email is required.");
        }
        accountEmail = accountEmail.strip().toLowerCase(java.util.Locale.ROOT);
        Objects.requireNonNull(location, "location");
        Objects.requireNonNull(state, "state");
        boolean assignmentRequired = state == CourierState.ASSIGNED || state == CourierState.CARRYING;
        if ((assignmentRequired && assignedOrderId == null) || (state == CourierState.IDLE && assignedOrderId != null)) {
            throw new IllegalArgumentException("Assigned and carrying couriers require an assignment, and idle couriers cannot have one.");
        }
        if (assignedOrderId != null && assignedOrderId < 1) {
            throw new IllegalArgumentException("Assigned order id must be positive.");
        }
        history = List.copyOf(history == null ? List.of() : history);
    }

    public Transition goOnDuty() { return transitionTo(CourierState.IDLE); }
    public Transition goOffDuty() { return transitionTo(CourierState.OFFLINE); }

    /** The existing account identity is reused instead of introducing a second courier identifier. */
    public String courierId() { return accountEmail; }

    public CourierProfile withLocation(Location newLocation) {
        return new CourierProfile(accountEmail, Objects.requireNonNull(newLocation, "location"), state,
                assignedOrderId, history);
    }

    public Transition assign(long orderId) {
        if (orderId < 1) return failure("order-id", "Order id must be positive.");
        if (state != CourierState.IDLE) return failure("state", "Only an idle courier can receive an assignment.");
        return success(CourierState.ASSIGNED, orderId);
    }

    public Transition confirmPickup(long orderId) {
        if (state != CourierState.ASSIGNED || !Objects.equals(assignedOrderId, orderId)) {
            return failure("assignment", "Courier has not been assigned this order.");
        }
        return success(CourierState.CARRYING, orderId);
    }

    public Transition confirmDelivery(long orderId) {
        if (state != CourierState.CARRYING || !Objects.equals(assignedOrderId, orderId)) {
            return failure("assignment", "Courier is not carrying this order.");
        }
        return success(CourierState.IDLE, null);
    }

    public Transition releaseAssignment(long orderId) {
        if (state != CourierState.ASSIGNED || !Objects.equals(assignedOrderId, orderId)) {
            return failure("assignment", "Courier has not been assigned this order.");
        }
        return success(CourierState.IDLE, null);
    }

    /** An offline courier retains a ready assignment until the operator replaces it. */
    public boolean isStalledFor(long orderId) {
        return state == CourierState.OFFLINE && Objects.equals(assignedOrderId, orderId);
    }

    /** Clears the old side of an operator reassignment without bringing the courier online. */
    public Transition releaseStalledAssignment(long orderId) {
        if (!isStalledFor(orderId)) {
            return failure("assignment", "Courier does not hold this stalled order.");
        }
        return success(CourierState.OFFLINE, null);
    }

    public CourierProfile recordUpdate(CourierProfile replacement) {
        requireSameCourier(replacement);
        List<StateTransition> recorded = new ArrayList<>(history);
        if (state != replacement.state) {
            if (!state.canTransitionTo(replacement.state)) throw new IllegalArgumentException("Invalid courier state transition.");
            recorded.add(StateTransition.create(state.name(), replacement.state.name()));
        }
        return new CourierProfile(replacement.accountEmail, replacement.location, replacement.state,
                replacement.assignedOrderId, recorded);
    }

    public void requireSameCourier(CourierProfile replacement) {
        if (replacement == null || !accountEmail.equals(replacement.accountEmail)) {
            throw new IllegalArgumentException("An update must keep the courier ID.");
        }
    }

    private Transition transitionTo(CourierState target) {
        if (!state.canTransitionTo(target)) return failure("state", "Invalid courier state transition.");
        if (state == CourierState.OFFLINE && assignedOrderId != null) {
            return failure("assignment", "The stalled order must be reassigned before this courier can go on duty.");
        }
        if (state == CourierState.ASSIGNED && target == CourierState.OFFLINE) {
            return success(target, assignedOrderId);
        }
        if (state == CourierState.ASSIGNED || state == CourierState.CARRYING) {
            return failure("assignment", "Use the matching assignment operation for this transition.");
        }
        return success(target, null);
    }

    private Transition success(CourierState target, Long orderId) {
        return new Transition(new CourierProfile(accountEmail, location, target, orderId, history), List.of());
    }
    private static Transition failure(String field, String message) {
        return new Transition(null, List.of(new CourierError(field, message)));
    }

    public record Transition(CourierProfile courier, List<CourierError> errors) {}
}
