package application.order;

import application.security.AuthorizationResult;
import application.security.PermissionService;
import application.security.ResourceTarget;
import domain.order.Order;
import domain.reg.Action;
import domain.restaurant.Restaurant;
import technicalservices.persistence.Database;

import java.util.ArrayList;
import java.util.List;

// Order history use case: a customer's own orders, or the orders sent to a restaurant.
public final class ViewOrders {

    private ViewOrders() {}

    // refusal is null when the account may see the orders
    public record Result(AuthorizationResult refusal, List<Order> orders) {}

    public static Result mine(String email) {
        PermissionService permissions = PermissionService.shared();
        AuthorizationResult refusal = permissions.authorize(email, Action.VIEW_MY_ORDERS, null);
        if (!refusal.allowed()) {
            return new Result(refusal, List.of());
        }
        List<Order> orders = new ArrayList<>();
        Database db = Database.getInstance();
        for (Restaurant restaurant : db.restaurants().findAll()) {
            for (Order order : db.orders().findByRestaurant(restaurant.name())) {
                if (order.customerId().equals(email) && permissions.authorize(email,
                        Action.VIEW_ORDER, ResourceTarget.order(order.id())).allowed()) orders.add(order);
            }
        }
        return new Result(null, orders);
    }

    // An empty restaurantName means the account's own restaurant
    public static Result forRestaurant(String email, String accountRestaurant, String restaurantName) {
        if (restaurantName.isEmpty()) restaurantName = accountRestaurant;
        PermissionService permissions = PermissionService.shared();
        AuthorizationResult refusal = permissions.authorize(email, Action.VIEW_RESTAURANT_ORDERS,
                ResourceTarget.restaurant(restaurantName));
        if (!refusal.allowed()) {
            return new Result(refusal, List.of());
        }
        List<Order> orders = new ArrayList<>();
        for (Order order : Database.getInstance().orders().findByRestaurant(restaurantName)) {
            // The permission service checks each order's stored restaurant association.
            if (permissions.authorize(email, Action.VIEW_RESTAURANT_ORDERS,
                    ResourceTarget.restaurant(order.restaurantName())).allowed()) {
                orders.add(order);
            }
        }
        return new Result(null, orders);
    }
}
