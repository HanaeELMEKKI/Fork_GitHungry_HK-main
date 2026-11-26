package domain.order;

import domain.common.StateTransition;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

// Cannot be built without a state; a new order is always PLACED
public record Order(long id, String customerId, String restaurantName, List<OrderLine> lines, OrderState state,
                    String rejectionReason, List<StateTransition> history) {

    public Order(long id, String customerId, String restaurantName, List<OrderLine> lines, OrderState state,
                 String rejectionReason) {
        this(id, customerId, restaurantName, lines, state, rejectionReason, List.of());
    }

    // Retains the existing constructor for snapshots that are not rejected.
    public Order(long id, String customerId, String restaurantName, List<OrderLine> lines, OrderState state) {
        this(id, customerId, restaurantName, lines, state, "");
    }

    public Order {
        Objects.requireNonNull(state, "state");
        rejectionReason = rejectionReason == null ? "" : rejectionReason.strip();
        if (state == OrderState.REJECTED && rejectionReason.isEmpty()) {
            throw new IllegalArgumentException("A rejection reason is required.");
        }
        if (state != OrderState.REJECTED && !rejectionReason.isEmpty()) {
            throw new IllegalArgumentException("Only rejected orders may carry a reason.");
        }
        if (lines == null || lines.isEmpty()) {
            throw new IllegalArgumentException("An order needs at least one item.");
        }
        lines = List.copyOf(lines);
        history = List.copyOf(history);
        for (OrderLine line : lines) {
            if (line.itemName() == null || line.itemName().isBlank()) {
                throw new IllegalArgumentException("Item name is required.");
            }
            if (line.quantity() < 1) {
                throw new IllegalArgumentException("Quantity must be at least 1.");
            }
            if (line.unitPriceCents() < 0) {
                throw new IllegalArgumentException("Unit price cannot be negative.");
            }
        }
    }

    // Returns a new snapshot only when the current state permits the change.
    public Transition transitionTo(OrderState target) {
        return transitionTo(target, "");
    }

    public Transition transitionTo(OrderState target, String reason) {
        OrderError error = state.transitionError(target);
        if (error != null) return new Transition(null, List.of(error));
        String cleanReason = reason == null ? "" : reason.strip();
        OrderError reasonError = reasonError(target, cleanReason);
        if (reasonError != null) return new Transition(null, List.of(reasonError));
        return new Transition(new Order(id, customerId, restaurantName, lines, target, cleanReason, history), List.of());
    }

    // Only a rejection carries a reason, and it must have one; null when the reason fits the target
    public static OrderError reasonError(OrderState target, String reason) {
        boolean blank = reason == null || reason.isBlank();
        if (target == OrderState.REJECTED && blank) {
            return new OrderError("reason", "A rejection reason is required.");
        }
        if (target != OrderState.REJECTED && !blank) {
            return new OrderError("reason", "Only rejected orders may carry a reason.");
        }
        return null;
    }

    // Errors for the requested lines, numbered from 1; empty when every line can be ordered
    public static List<OrderError> lineErrors(List<OrderLine> lines) {
        List<OrderError> errors = new ArrayList<>();
        if (lines == null || lines.isEmpty()) {
            errors.add(new OrderError("item-name", "Add at least one item."));
            return errors;
        }
        for (int i = 0; i < lines.size(); i++) {
            OrderLine line = lines.get(i);
            String item = "Item " + (i + 1);
            if (line.itemName() == null || line.itemName().isBlank()) {
                errors.add(new OrderError("item-name", item + " needs a name."));
            }
            if (line.quantity() < 1) {
                errors.add(new OrderError("quantity", item + " quantity must be at least 1."));
            }
            if (line.unitPriceCents() < 0) {
                errors.add(new OrderError("unit-price-cents", item + " price cannot be negative."));
            }
        }
        return errors;
    }

    // Throws IllegalArgumentException when replacement is not this same order with the same items
    public void requireSameOrder(Order replacement) {
        if (id != replacement.id() || !customerId.equals(replacement.customerId())
                || !restaurantName.equals(replacement.restaurantName()) || !lines.equals(replacement.lines())) {
            throw new IllegalArgumentException("An update must keep the order's identity and items.");
        }
    }

    // The snapshot for this order moving to replacement's state, with the change added to its history.
    // Even if a caller skips transitionTo, a skipped or backwards state throws IllegalArgumentException.
    public Order recordTransition(Order replacement) {
        OrderError invalid = state.transitionError(replacement.state());
        if (invalid != null) {
            throw new IllegalArgumentException(invalid.message());
        }
        List<StateTransition> recorded = new ArrayList<>(history);
        recorded.add(StateTransition.create(state.name(), replacement.state().name()));
        return new Order(replacement.id(), replacement.customerId(), replacement.restaurantName(),
                replacement.lines(), replacement.state(), replacement.rejectionReason(), recorded);
    }

    // A rejected transition carries errors and no replacement order.
    public record Transition(Order order, List<OrderError> errors) {}
}
