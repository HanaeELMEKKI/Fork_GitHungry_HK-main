package domain.order;

// Checks the transitions allowed by one order state.
public interface OrderLifecycleState {
    OrderError transitionError(OrderState target);
}
