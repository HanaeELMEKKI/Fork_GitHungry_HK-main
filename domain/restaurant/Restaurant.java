package domain.restaurant;

import domain.common.Location;
import domain.order.OrderError;
import domain.order.OrderLine;

import java.util.ArrayList;
import java.util.List;

public record Restaurant(String name, RestaurantStatus status, List<MenuItem> items, Location location) {

    // Kept for existing order workflows and restaurants that genuinely have no map location.
    public Restaurant(String name, RestaurantStatus status, List<MenuItem> items) {
        this(name, status, items, null);
    }

    public Restaurant {
        items = List.copyOf(items);
    }

    // Customers can browse the menu only while the restaurant is open
    public boolean isOpen() {
        return status == RestaurantStatus.OPEN;
    }

    // null when the menu has no item with exactly this name
    public MenuItem findItemByName(String itemName) {
        for (MenuItem item : items) {
            if (item.name().equals(itemName)) {
                return item;
            }
        }
        return null;
    }

    // Priced from the menu; an item that is not on the menu gets price 0 so orderErrors reports it
    public OrderLine lineFor(String itemName, int quantity) {
        MenuItem item = findItemByName(itemName);
        return new OrderLine(itemName, quantity, item == null ? 0 : item.priceCents());
    }

    // Reasons this restaurant cannot take an order for these lines; empty when it can
    public List<OrderError> orderErrors(List<OrderLine> lines) {
        List<OrderError> errors = new ArrayList<>();
        if (status == RestaurantStatus.PAUSED) {
            errors.add(new OrderError("restaurant-name", name + " is paused and not taking orders right now."));
        } else if (status == RestaurantStatus.CLOSED) {
            errors.add(new OrderError("restaurant-name", name + " is closed."));
        }
        if (lines == null) {
            return errors;
        }
        for (OrderLine line : lines) {
            if (line.itemName() == null || line.itemName().isBlank()) {
                continue;
            }
            MenuItem menuItem = findItemByName(line.itemName());
            if (menuItem == null) {
                errors.add(new OrderError("item-name", line.itemName() + " is not on the " + name + " menu."));
            } else if (menuItem.soldOut()) {
                errors.add(new OrderError("item-name", line.itemName() + " is sold out."));
            }
        }
        return errors;
    }

    // itemId is the item being edited, or null for a new item.
    // Names must be unique on a menu because customers order items by name.
    public List<MenuError> itemErrors(String itemId, String itemName, int priceCents) {
        List<MenuError> errors = new ArrayList<>();
        if (itemName == null || itemName.isBlank()) {
            errors.add(new MenuError("name", "Item name is required."));
        } else {
            for (MenuItem other : items) {
                if (!other.id().equals(itemId) && other.name().equalsIgnoreCase(itemName.strip())) {
                    errors.add(new MenuError("name", itemName.strip() + " is already on the menu."));
                }
            }
        }
        if (priceCents < 0) {
            errors.add(new MenuError("price", "Price cannot be negative."));
        }
        return errors;
    }

    // null when the menu has no item with this id
    public MenuItem findItem(String itemId) {
        for (MenuItem item : items) {
            if (item.id().equals(itemId)) {
                return item;
            }
        }
        return null;
    }

    // Returns a copy of this restaurant where the item with the same id is replaced,
    // or added at the end if the menu does not have it yet
    public Restaurant withItem(MenuItem changed) {
        List<MenuItem> newItems = new ArrayList<>();
        boolean replaced = false;
        for (MenuItem item : items) {
            if (item.id().equals(changed.id())) {
                newItems.add(changed);
                replaced = true;
            } else {
                newItems.add(item);
            }
        }
        if (!replaced) {
            newItems.add(changed);
        }
        return new Restaurant(name, status, newItems, location);
    }
}
