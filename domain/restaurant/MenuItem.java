package domain.restaurant;

import java.util.Objects;

// Prices are in cents so they add up without rounding errors
public record MenuItem(String id, String name, int priceCents, MenuItemStatus status) {

    public MenuItem {
        if (id == null || id.isBlank()) {
            throw new IllegalArgumentException("Menu item id is required.");
        }
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("Menu item name is required.");
        }
        if (priceCents < 0) {
            throw new IllegalArgumentException("Price cannot be negative.");
        }
        Objects.requireNonNull(status, "status");
    }

    public boolean soldOut() {
        return status == MenuItemStatus.SOLD_OUT;
    }
}
