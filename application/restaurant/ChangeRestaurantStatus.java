package application.restaurant;

import domain.restaurant.Restaurant;
import domain.restaurant.RestaurantStatus;
import technicalservices.persistence.Database;
import technicalservices.persistence.RestaurantRepository;

import java.util.List;
import java.util.Objects;

// Application operation only. The caller must authorize pause/reopen before exposing them to users.
public final class ChangeRestaurantStatus {

    private final RestaurantRepository restaurants;

    public ChangeRestaurantStatus(RestaurantRepository restaurants) {
        this.restaurants = Objects.requireNonNull(restaurants, "restaurants");
    }

    // Changes restaurants in the shared database
    public static ChangeRestaurantStatus shared() {
        return new ChangeRestaurantStatus(Database.getInstance().restaurants());
    }

    public record StatusError(String field, String message) {}

    // restaurant is null when errors is not empty
    public record Result(Restaurant restaurant, List<StatusError> errors) {}

    public Result pause(String restaurantName) {
        return change(restaurantName, RestaurantStatus.PAUSED);
    }

    // Explicitly supports reopening CLOSED restaurants; authorization belongs to the caller.
    public Result reopen(String restaurantName) {
        return change(restaurantName, RestaurantStatus.OPEN);
    }

    private Result change(String restaurantName, RestaurantStatus target) {
        if (restaurantName == null || restaurantName.isBlank()) {
            return failure("restaurant-name", "Restaurant name is required.");
        }
        Restaurant restaurant = restaurants.findByName(restaurantName);
        if (restaurant == null) {
            return failure("restaurant-name", "Restaurant was not found.");
        }
        if (!restaurant.status().canChangeTo(target)) {
            return failure("status", "Closed restaurants cannot be paused.");
        }
        if (restaurant.status() == target) {
            return new Result(restaurant, List.of());
        }

        Restaurant updated = new Restaurant(restaurant.name(), target, restaurant.items(), restaurant.location());
        if (!restaurants.replace(restaurant, updated)) {
            return failure("status", "Restaurant was updated by another operation. Try again.");
        }
        return new Result(updated, List.of());
    }

    private static Result failure(String field, String message) {
        return new Result(null, List.of(new StatusError(field, message)));
    }
}
