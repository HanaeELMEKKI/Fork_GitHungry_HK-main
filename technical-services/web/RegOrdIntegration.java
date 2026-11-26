package technicalservices.web;

import application.order.BrowseMenus;
import application.order.ChangeOrderState;
import application.order.ManageMenu;
import application.order.Orders;
import application.order.PlaceOrder;
import application.order.ViewOrders;
import application.delivery.ConfirmDelivery;
import application.delivery.ConfirmPickup;
import application.delivery.ReassignOrder;
import application.delivery.RespondToOffer;
import application.pricing.RefundOrder;
import application.reg.LoginAccount;
import application.reg.SessionManager;
import application.restaurant.ChangeRestaurantStatus;
import application.security.AuthorizationResult;
import application.security.PermissionService;
import application.security.ResourceTarget;
import com.fasterxml.jackson.annotation.JsonInclude;
import domain.order.Order;
import domain.order.OrderError;
import domain.reg.Action;
import domain.reg.FieldError;
import domain.restaurant.MenuItem;
import domain.restaurant.MenuItemStatus;
import domain.restaurant.Restaurant;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.UrlPathHelper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

// Thin HTTP adapters; sessions, permissions, validation and transitions remain in their existing services.
// Every route needs an authenticated session, so a request is checked in the order 401, 404, 405, 413, 400.
// Reads are GET with a query string, commands are POST with a form body; both answer with JSON, errors included.
@RestController
class RegOrdIntegration {
    static final List<String> ROUTES = List.of(
            "/api/orders", "/api/orders/cancel", "/api/orders/accept", "/api/orders/reject",
            "/api/orders/prepare", "/api/orders/ready", "/api/orders/pickup", "/api/orders/delivery", "/api/orders/refund",
            "/api/orders/offer/accept", "/api/orders/offer/decline", "/api/orders/reassign",
            "/api/orders/mine", "/api/orders/restaurant",
            "/api/restaurants", "/api/menus", "/api/restaurants/pause", "/api/restaurants/reopen",
            "/api/menus/status", "/api/menus/update", "/api/menus/add");
    private static final List<String> READS = List.of(
            "/api/restaurants", "/api/menus", "/api/orders/mine", "/api/orders/restaurant");
    private static final PermissionService PERMISSIONS = PermissionService.shared();

    // Successful reads and restaurant or menu changes; null components are left out
    @JsonInclude(JsonInclude.Include.NON_NULL)
    record DataResponse(boolean ok, List<RestaurantJson> restaurants, RestaurantJson restaurant,
                        List<ItemJson> items, ItemJson item, List<OrderJson> orders) {}

    record RestaurantJson(String name, String status) {}

    record ItemJson(String id, String name, int priceCents, String status) {}

    record OrderJson(String orderId, String restaurantName, String state, String rejectionReason,
                     List<LineJson> lines) {}

    record LineJson(String itemName, int quantity, int unitPriceCents) {}

    private final SessionManager sessions;

    RegOrdIntegration(SessionManager sessions) {
        this.sessions = sessions;
    }

    // Every method, and any path below these, so unknown paths and wrong methods get JSON errors too
    @RequestMapping({"/api/orders/**", "/api/restaurants/**", "/api/menus/**"})
    ResponseEntity<?> handle(HttpServletRequest request, HttpServletResponse response) throws IOException {
        LoginAccount.Identity identity = SessionCookie.authenticatedIdentity(request, response, sessions);
        if (identity == null) {
            return SessionCookie.sessionRequired();
        }
        String path = UrlPathHelper.defaultInstance.getPathWithinApplication(request);
        if (!ROUTES.contains(path)) {
            return failure(HttpStatus.NOT_FOUND, "request", "Endpoint was not found.");
        }
        boolean read = READS.contains(path);
        String method = read ? "GET" : "POST";
        if (!request.getMethod().equals(method)) {
            return ResponseEntity.status(HttpStatus.METHOD_NOT_ALLOWED).header(HttpHeaders.ALLOW, method)
                    .contentType(FormEndpoint.JSON)
                    .body(error("request", "Use " + method + " for this endpoint."));
        }
        String encoded = request.getQueryString();
        if (!read) {
            // Read from the raw stream so the servlet container never parses the body as parameters
            byte[] body = request.getInputStream().readNBytes(FormEndpoint.MAX_BODY_BYTES + 1);
            if (body.length > FormEndpoint.MAX_BODY_BYTES) {
                return failure(HttpStatus.PAYLOAD_TOO_LARGE, "request", "Request body is too large.");
            }
            encoded = new String(body, StandardCharsets.UTF_8);
        }
        Map<String, List<String>> form;
        try {
            form = FormEndpoint.parse(encoded == null ? "" : encoded);
        } catch (IllegalArgumentException e) {
            return failure(HttpStatus.BAD_REQUEST, "request", "Request must be valid form encoding.");
        }
        return read ? read(identity, path, form) : command(identity, path, form);
    }

    // Null when allowed, otherwise the error response for the refusal
    private static ResponseEntity<ApiResponse> refusal(LoginAccount.Identity identity, Action action,
                                                       ResourceTarget target) {
        AuthorizationResult result = PERMISSIONS.authorize(identity.email(), action, target);
        return result.allowed() ? null : refusal(result);
    }

    private static ResponseEntity<ApiResponse> refusal(AuthorizationResult result) {
        HttpStatus status = switch (result.status()) {
            case UNAUTHENTICATED -> HttpStatus.UNAUTHORIZED;
            case FORBIDDEN -> HttpStatus.FORBIDDEN;
            case NOT_FOUND_OR_INACCESSIBLE -> HttpStatus.NOT_FOUND;
            default -> HttpStatus.BAD_REQUEST;
        };
        return failure(status, "permission", result.reason());
    }

    // Sends a POST route to the method for its group of routes
    private static ResponseEntity<?> command(LoginAccount.Identity identity, String path,
                                             Map<String, List<String>> form) {
        if (path.equals("/api/orders")) {
            return placeOrder(identity, form);
        } else if (path.startsWith("/api/orders/")) {
            return orderCommand(identity, path, form);
        } else if (path.startsWith("/api/restaurants/")) {
            return restaurantCommand(identity, path, value(form, "restaurant-name"));
        } else {
            return menuCommand(identity, path, form);
        }
    }

    private static ResponseEntity<?> placeOrder(LoginAccount.Identity identity, Map<String, List<String>> form) {
        String restaurant = value(form, "restaurant-name");
        ResponseEntity<ApiResponse> refused = refusal(identity, Action.PLACE_ORDER, ResourceTarget.restaurant(restaurant));
        if (refused != null) return refused;
        return ok(ApiResponse.of(place(identity.email(), restaurant, form)));
    }

    // Every /api/orders/... route except the offer replies needs an order id first
    private static ResponseEntity<?> orderCommand(LoginAccount.Identity identity, String path,
                                                  Map<String, List<String>> form) {
        if (path.equals("/api/orders/offer/accept") || path.equals("/api/orders/offer/decline")) {
            return respondToOffer(identity, path.equals("/api/orders/offer/accept"));
        }
        long id;
        try {
            id = Long.parseLong(value(form, "order-id"));
        } catch (NumberFormatException e) {
            return failure(HttpStatus.BAD_REQUEST, "order-id", "Order id must be a positive whole number.");
        }
        return switch (path) {
            case "/api/orders/refund" -> refund(identity, id);
            case "/api/orders/reassign" -> reassign(identity, id);
            case "/api/orders/pickup", "/api/orders/delivery" -> confirmCourierStep(identity, path, id);
            default -> changeOrderState(identity, path, id, form);
        };
    }

    private static ResponseEntity<?> respondToOffer(LoginAccount.Identity identity, boolean accept) {
        Action action = accept ? Action.ACCEPT_OFFER : Action.DECLINE_OFFER;
        ResponseEntity<ApiResponse> refused = refusal(identity, action, null);
        if (refused != null) return refused;
        RespondToOffer.Result result = accept
                ? RespondToOffer.shared().accept(identity.email())
                : RespondToOffer.shared().decline(identity.email());
        if (result.reason() != null) return ok(error("offer", result.reason()));
        return ok(deliveryResponse(Orders.repository().findById(result.orderId())));
    }

    private static ResponseEntity<?> refund(LoginAccount.Identity identity, long id) {
        RefundOrder.Result result = RefundOrder.shared().refund(identity.email(), id);
        if (result.refusal() != null) return refusal(result.refusal());
        if (result.reason() != null) return failure(HttpStatus.CONFLICT, "refund", result.reason());
        return ok(ApiResponse.of(result.order()));
    }

    private static ResponseEntity<?> reassign(LoginAccount.Identity identity, long id) {
        ResponseEntity<ApiResponse> refused = refusal(identity, Action.REASSIGN_ORDER, ResourceTarget.order(id));
        if (refused != null) return refused;
        String reason = ReassignOrder.shared().reassign(id);
        if (reason != null) return ok(error("state", reason));
        return ok(deliveryResponse(Orders.repository().findById(id)));
    }

    // Only couriers may confirm, and the use case checks that this order is the courier's own
    private static ResponseEntity<?> confirmCourierStep(LoginAccount.Identity identity, String path, long id) {
        boolean pickup = path.equals("/api/orders/pickup");
        Action action = pickup ? Action.CONFIRM_PICKUP : Action.CONFIRM_DELIVERY;
        ResponseEntity<ApiResponse> refused = refusal(identity, action, null);
        if (refused != null) return refused;
        String reason = pickup
                ? ConfirmPickup.shared().confirm(identity.email(), id).reason()
                : ConfirmDelivery.shared().confirm(identity.email(), id).reason();
        if (reason != null) return ok(error("state", reason));
        return ok(deliveryResponse(Orders.repository().findById(id)));
    }

    // Cancel, accept, reject, prepare and ready all go through the order state machine
    private static ResponseEntity<?> changeOrderState(LoginAccount.Identity identity, String path, long id,
                                                      Map<String, List<String>> form) {
        Action action = switch (path) {
            case "/api/orders/cancel" -> Action.CANCEL_ORDER;
            case "/api/orders/accept" -> Action.ACCEPT_ORDER;
            case "/api/orders/reject" -> Action.REJECT_ORDER;
            case "/api/orders/prepare" -> Action.START_PREPARING;
            case "/api/orders/ready" -> Action.MARK_READY;
            default -> throw new IllegalArgumentException("Unknown order action.");
        };
        ChangeOrderState.Outcome outcome = ChangeOrderState.run(identity.email(), action, id,
                value(form, "restaurant-name"), value(form, "reason"));
        if (outcome.refusal() != null) return refusal(outcome.refusal());
        if (outcome.notFound()) return failure(HttpStatus.NOT_FOUND, "order-id", "Order was not found.");
        return ok(ApiResponse.of(outcome.result()));
    }

    private static ResponseEntity<?> restaurantCommand(LoginAccount.Identity identity, String path,
                                                       String restaurant) {
        Action action = path.endsWith("/pause") ? Action.PAUSE_RESTAURANT : Action.REOPEN_RESTAURANT;
        ResponseEntity<ApiResponse> refused = refusal(identity, action, ResourceTarget.restaurant(restaurant));
        if (refused != null) return refused;
        ChangeRestaurantStatus service = ChangeRestaurantStatus.shared();
        ChangeRestaurantStatus.Result result = action == Action.PAUSE_RESTAURANT
                ? service.pause(restaurant) : service.reopen(restaurant);
        if (!result.errors().isEmpty()) {
            return ok(ApiResponse.of(result.errors().stream()
                    .map(error -> new FieldError(error.field(), error.message())).toList()));
        }
        return ok(new DataResponse(true, null, restaurantJson(result.restaurant()), null, null, null));
    }

    private static ResponseEntity<?> menuCommand(LoginAccount.Identity identity, String path,
                                                 Map<String, List<String>> form) {
        String restaurant = value(form, "restaurant-name");
        ResponseEntity<ApiResponse> refused = refusal(identity, Action.MANAGE_MENU, ResourceTarget.restaurant(restaurant));
        if (refused != null) return refused;
        MenuItemStatus status = menuItemStatus(value(form, "status"));
        if (path.equals("/api/menus/status")) {
            return menuResponse(ManageMenu.setItemStatus(restaurant, value(form, "item-id"), status));
        }
        int price;
        try {
            price = Integer.parseInt(value(form, "price-cents"));
        } catch (NumberFormatException e) {
            return failure(HttpStatus.BAD_REQUEST, "price", "Price must be a whole number of cents.");
        }
        return menuResponse(path.equals("/api/menus/add")
                ? ManageMenu.addItem(restaurant, value(form, "name"), price)
                : ManageMenu.updateItem(restaurant, value(form, "item-id"), value(form, "name"), price, status));
    }

    // Null when the status is missing or unknown
    private static MenuItemStatus menuItemStatus(String status) {
        return switch (status) {
            case "available" -> MenuItemStatus.AVAILABLE;
            case "sold_out" -> MenuItemStatus.SOLD_OUT;
            default -> null;
        };
    }

    private static ResponseEntity<?> menuResponse(ManageMenu.Result result) {
        if (!result.errors().isEmpty()) {
            return ok(ApiResponse.of(result.errors().stream()
                    .map(error -> new FieldError(error.field(), error.message())).toList()));
        }
        return ok(new DataResponse(true, null, null, null, itemJson(result.item()), null));
    }

    private static PlaceOrder.Result place(String email, String restaurantName, Map<String, List<String>> form) {
        List<String> names = form.getOrDefault("item-name", List.of());
        List<String> quantities = form.getOrDefault("quantity", List.of());
        if (names.size() != quantities.size()) {
            return new PlaceOrder.Result(null, List.of(new OrderError("quantity", "Each item needs a quantity.")));
        }
        List<Integer> parsed = new ArrayList<>();
        List<OrderError> errors = new ArrayList<>();
        for (int i = 0; i < names.size(); i++) {
            try {
                parsed.add(Integer.parseInt(quantities.get(i).strip()));
            } catch (NumberFormatException e) {
                errors.add(new OrderError("quantity", "Item " + (i + 1) + " quantity must be a whole number."));
            }
        }
        return errors.isEmpty() ? PlaceOrder.placeFromMenu(email, restaurantName, names, parsed)
                : new PlaceOrder.Result(null, errors);
    }

    private static ResponseEntity<?> read(LoginAccount.Identity identity, String path,
                                          Map<String, List<String>> form) {
        String restaurantName = value(form, "restaurant-name");
        if (path.equals("/api/restaurants")) {
            BrowseMenus.Restaurants result = BrowseMenus.restaurants(identity.email());
            if (result.refusal() != null) return refusal(result.refusal());
            return ok(new DataResponse(true, result.restaurants().stream().map(RegOrdIntegration::restaurantJson)
                    .toList(), null, null, null, null));
        } else if (path.equals("/api/menus")) {
            BrowseMenus.Menu result = BrowseMenus.menu(identity.email(), identity.role(), restaurantName);
            if (result.refusal() != null) return refusal(result.refusal());
            Restaurant restaurant = result.restaurant();
            return ok(new DataResponse(true, null, restaurantJson(restaurant),
                    restaurant.items().stream().map(RegOrdIntegration::itemJson).toList(), null, null));
        } else {
            ViewOrders.Result result = path.equals("/api/orders/mine")
                    ? ViewOrders.mine(identity.email())
                    : ViewOrders.forRestaurant(identity.email(), identity.restaurantName(), restaurantName);
            if (result.refusal() != null) return refusal(result.refusal());
            return ok(new DataResponse(true, null, null, null, null,
                    result.orders().stream().map(RegOrdIntegration::orderJson).toList()));
        }
    }

    private static RestaurantJson restaurantJson(Restaurant restaurant) {
        return new RestaurantJson(restaurant.name(), lower(restaurant.status()));
    }

    private static ItemJson itemJson(MenuItem item) {
        return new ItemJson(item.id(), item.name(), item.priceCents(), lower(item.status()));
    }

    private static OrderJson orderJson(Order order) {
        List<LineJson> lines = order.lines().stream()
                .map(line -> new LineJson(line.itemName(), line.quantity(), line.unitPriceCents())).toList();
        return new OrderJson(Long.toString(order.id()), order.restaurantName(), lower(order.state()),
                order.rejectionReason(), lines);
    }

    private static ApiResponse deliveryResponse(Order order) {
        return new ApiResponse(true, Long.toString(order.id()), lower(order.state()), null, null, null);
    }

    private static String lower(Enum<?> value) { return value.name().toLowerCase(Locale.ROOT); }
    private static String value(Map<String, List<String>> form, String key) {
        return FormEndpoint.first(form, key, "");
    }
    private static ApiResponse error(String field, String message) {
        return ApiResponse.of(List.of(new FieldError(field, message)));
    }
    private static ResponseEntity<ApiResponse> failure(HttpStatus status, String field, String message) {
        return ResponseEntity.status(status).contentType(FormEndpoint.JSON).body(error(field, message));
    }
    private static <T> ResponseEntity<T> ok(T body) {
        return ResponseEntity.ok().contentType(FormEndpoint.JSON).body(body);
    }
}
