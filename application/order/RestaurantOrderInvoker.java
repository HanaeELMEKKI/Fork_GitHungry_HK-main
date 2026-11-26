package application.order;

import domain.order.Order;
import domain.order.OrderError;
import domain.order.PreparationQueue;
import technicalservices.persistence.OrderRepository;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

// Runs restaurant commands with common ownership, permission and state-change hooks.
public final class RestaurantOrderInvoker {
    private static final RestaurantOrderInvoker SHARED = new RestaurantOrderInvoker(
            Orders.repository(), Orders.queue(), command -> List.of(), (before, after) -> {});
    private final OrderRepository repository;
    private final PreparationQueue queue;
    private final PermissionCheck permissions;
    private final StateChangeListener changes;

    // Task.22 can supply a session-based permission check here.
    @FunctionalInterface
    public interface PermissionCheck {
        List<OrderError> check(RestaurantOrderCommand command);
    }

    // Task.23/24 can record event IDs and console output here, once per successful action.
    @FunctionalInterface
    public interface StateChangeListener {
        void changed(Order before, Order after);
    }

    public RestaurantOrderInvoker(OrderRepository repository, PreparationQueue queue,
                                  PermissionCheck permissions, StateChangeListener changes) {
        this.repository = Objects.requireNonNull(repository);
        this.queue = Objects.requireNonNull(queue);
        this.permissions = Objects.requireNonNull(permissions);
        this.changes = Objects.requireNonNull(changes);
    }

    public static RestaurantOrderInvoker shared() { return SHARED; }

    public PlaceOrder.Result execute(RestaurantOrderCommand command) {
        Objects.requireNonNull(command, "command");
        List<OrderError> errors = new ArrayList<>();
        if (command.restaurantName() == null || command.restaurantName().isBlank()) {
            errors.add(new OrderError("restaurant-name", "Restaurant name is required."));
        }
        long id = 0;
        if (command.orderId() == null || command.orderId().isBlank()) {
            errors.add(new OrderError("order-id", "Order id is required."));
        } else {
            try {
                id = Long.parseLong(command.orderId());
            } catch (NumberFormatException e) {
                errors.add(new OrderError("order-id", "Order id must be a whole number."));
            }
        }
        errors.addAll(command.requestErrors());
        errors.addAll(permissions.check(command));
        if (!errors.isEmpty()) return new PlaceOrder.Result(null, List.copyOf(errors));

        // The repository lock also covers queue updates, matching placement and cancellation.
        synchronized (repository) {
            synchronized (queue) {
                Order before = repository.findById(id);
                if (before == null || !before.restaurantName().equals(command.restaurantName())) {
                    return failure("order-id", "Order was not found.");
                }
                errors.addAll(command.validate(before, queue));
                Order.Transition transition = command.execute(before);
                errors.addAll(transition.errors());
                if (!errors.isEmpty()) return new PlaceOrder.Result(null, List.copyOf(errors));
                Order after = transition.order();
                if (!repository.replace(before, after)) {
                    return failure("state", "Order changed. Try again.");
                }
                after = repository.findById(after.id());
                command.onSuccess(after, queue);
                changes.changed(before, after);
                return new PlaceOrder.Result(after, List.of());
            }
        }
    }

    private static PlaceOrder.Result failure(String field, String message) {
        return new PlaceOrder.Result(null, List.of(new OrderError(field, message)));
    }
}
