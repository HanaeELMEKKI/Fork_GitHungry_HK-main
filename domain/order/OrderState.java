package domain.order;

// Keeps the API state names and delegates transition rules to State pattern objects.
public enum OrderState {
    PLACED(new PlacedState()),
    ACCEPTED(new AcceptedState()),
    PREPARING(new PreparingState()),
    READY(new ReadyState()),
    PICKED_UP(new PickedUpState()),
    DELIVERED(new DeliveredState()),
    REFUNDED(new RefundedState()),
    REJECTED(new RejectedState()),
    CANCELLED(new CancelledState());

    private final OrderLifecycleState lifecycle;

    OrderState(OrderLifecycleState lifecycle) {
        this.lifecycle = lifecycle;
    }

    public OrderError transitionError(OrderState target) {
        return lifecycle.transitionError(target);
    }
}
