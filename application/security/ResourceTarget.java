package application.security;

// Identifies a resource, never its owner. Use one field at a time; VIEW_MY_ORDERS needs no target.
public record ResourceTarget(String restaurantName, Long orderId) {

    public static ResourceTarget restaurant(String name) {
        return new ResourceTarget(name, null);
    }

    public static ResourceTarget order(long id) {
        return new ResourceTarget(null, id);
    }
}
