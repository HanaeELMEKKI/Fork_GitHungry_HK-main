package application.order;

import domain.restaurant.MenuError;
import domain.restaurant.MenuItem;
import domain.restaurant.MenuItemStatus;
import domain.restaurant.Restaurant;
import technicalservices.persistence.Database;
import technicalservices.persistence.RestaurantRepository;

import java.util.List;
import java.util.Locale;

// Menu management use case. Restaurant staff can mark an item sold out or available,
// change its name or price, and add new items to their menu.
public final class ManageMenu {

    private ManageMenu() {}

    // item is null when errors is not empty
    public record Result(MenuItem item, List<MenuError> errors) {}

    public static Result setItemStatus(String restaurantName, String itemId, MenuItemStatus status) {
        Restaurant restaurant = restaurants().findByName(restaurantName);
        if (restaurant == null) {
            return failure("restaurant-name", "Restaurant " + restaurantName + " was not found.");
        }
        MenuItem item = restaurant.findItem(itemId);
        if (item == null) {
            return failure("item-id", "Menu item was not found.");
        }
        return updateItem(restaurantName, itemId, item.name(), item.priceCents(), status);
    }

    public static Result updateItem(String restaurantName, String itemId, String name, int priceCents,
                                    MenuItemStatus status) {
        Restaurant restaurant = restaurants().findByName(restaurantName);
        if (restaurant == null) {
            return failure("restaurant-name", "Restaurant " + restaurantName + " was not found.");
        }
        if (restaurant.findItem(itemId) == null) {
            return failure("item-id", "Menu item was not found.");
        }

        List<MenuError> errors = restaurant.itemErrors(itemId, name, priceCents);
        if (status == null) {
            errors.add(new MenuError("status", "Choose available or sold out."));
        }
        if (!errors.isEmpty()) {
            return new Result(null, errors);
        }
        return save(restaurant, new MenuItem(itemId, name.strip(), priceCents, status));
    }

    // New items start as available
    public static Result addItem(String restaurantName, String name, int priceCents) {
        Restaurant restaurant = restaurants().findByName(restaurantName);
        if (restaurant == null) {
            return failure("restaurant-name", "Restaurant " + restaurantName + " was not found.");
        }

        List<MenuError> errors = restaurant.itemErrors(null, name, priceCents);
        if (!errors.isEmpty()) {
            return new Result(null, errors);
        }
        return save(restaurant, new MenuItem(newItemId(restaurant), name.strip(), priceCents, MenuItemStatus.AVAILABLE));
    }

    // Fails instead of overwriting when someone else changed the menu in the meantime
    private static Result save(Restaurant restaurant, MenuItem item) {
        if (!restaurants().replace(restaurant, restaurant.withItem(item))) {
            return failure("menu", "The menu was just changed by someone else. Try again.");
        }
        return new Result(item, List.of());
    }

    // For example boustan-4 for the fourth item on Boustan's menu
    private static String newItemId(Restaurant restaurant) {
        String prefix = restaurant.name().toLowerCase(Locale.ROOT).replace(' ', '-');
        return prefix + "-" + (restaurant.items().size() + 1);
    }

    private static RestaurantRepository restaurants() {
        return Database.getInstance().restaurants();
    }

    private static Result failure(String field, String message) {
        return new Result(null, List.of(new MenuError(field, message)));
    }
}
