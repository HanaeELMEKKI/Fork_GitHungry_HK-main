package application.order;

import domain.common.Location;
import domain.restaurant.Restaurant;
import technicalservices.persistence.Database;
import technicalservices.persistence.RestaurantRepository;

import java.util.List;
import java.util.Objects;

/** Read-only ORD query used by presentations that need restaurant positions. */
public final class ViewRestaurantLocations {
    private final RestaurantRepository restaurants;

    public ViewRestaurantLocations(RestaurantRepository restaurants) { this.restaurants = Objects.requireNonNull(restaurants); }
    public static ViewRestaurantLocations shared() { return new ViewRestaurantLocations(Database.getInstance().restaurants()); }

    public List<RestaurantLocation> view() {
        return restaurants.findAll().stream().map(ViewRestaurantLocations::map).toList();
    }

    private static RestaurantLocation map(Restaurant restaurant) {
        Location location = restaurant.location();
        return new RestaurantLocation(restaurant.name(), restaurant.name(), restaurant.status().name(),
                location == null ? null : location.latitude(), location == null ? null : location.longitude());
    }

    public record RestaurantLocation(String restaurantId, String name, String status, Double latitude, Double longitude) {}
}
