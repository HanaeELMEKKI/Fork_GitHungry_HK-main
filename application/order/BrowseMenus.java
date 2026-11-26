package application.order;

import application.security.AuthorizationResult;
import application.security.PermissionService;
import application.security.ResourceTarget;
import domain.reg.Action;
import domain.reg.Role;
import domain.restaurant.Restaurant;
import technicalservices.persistence.Database;

import java.util.List;

// Browse use case: the restaurants and menus a signed-in account may see.
public final class BrowseMenus {

    private BrowseMenus() {}

    // refusal is null when the account may browse
    public record Restaurants(AuthorizationResult refusal, List<Restaurant> restaurants) {}

    // refusal is null when the account may see the menu; restaurant is null otherwise
    public record Menu(AuthorizationResult refusal, Restaurant restaurant) {}

    public static Restaurants restaurants(String email) {
        PermissionService permissions = PermissionService.shared();
        // A targetless check establishes the role even when the restaurant list is empty.
        AuthorizationResult role = permissions.authorize(email, Action.BROWSE_MENU, ResourceTarget.restaurant(""));
        if (role.status() == AuthorizationResult.Status.FORBIDDEN) {
            return new Restaurants(role, List.of());
        }
        List<Restaurant> visible = Database.getInstance().restaurants().findAll().stream()
                .filter(restaurant -> permissions.authorize(email, Action.BROWSE_MENU,
                        ResourceTarget.restaurant(restaurant.name())).allowed())
                .toList();
        return new Restaurants(null, visible);
    }

    // Restaurant staff see their own menu to manage it; everyone else browses it
    public static Menu menu(String email, Role role, String restaurantName) {
        Action action = role == Role.RESTAURANT ? Action.VIEW_RESTAURANT_MENU : Action.BROWSE_MENU;
        AuthorizationResult permission = PermissionService.shared().authorize(email, action,
                ResourceTarget.restaurant(restaurantName));
        if (!permission.allowed()) {
            return new Menu(permission, null);
        }
        return new Menu(null, Database.getInstance().restaurants().findByName(restaurantName));
    }
}
