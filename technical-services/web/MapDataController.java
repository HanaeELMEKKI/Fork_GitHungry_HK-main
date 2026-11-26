package technicalservices.web;

import application.delivery.ViewDeliveryMapData;
import application.order.ViewRestaurantLocations;
import application.order.ViewRestaurantOrderCounts;
import application.reg.LoginAccount;
import application.reg.SessionManager;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

// Thin HTTP adapter for the simulator. ORD and DLV application queries supply state;
// this controller neither calculates dispatch decisions nor changes state.
@RestController
class MapDataController {

    private final SessionManager sessions;

    MapDataController(SessionManager sessions) {
        this.sessions = sessions;
    }

    @GetMapping("/api/map")
    ResponseEntity<?> map(HttpServletRequest request, HttpServletResponse response) {
        LoginAccount.Identity identity = SessionCookie.authenticatedIdentity(request, response, sessions);
        if (identity == null) {
            return SessionCookie.sessionRequired();
        }
        ViewDeliveryMapData.Snapshot delivery = ViewDeliveryMapData.shared().view();
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON).body(new MapResponse(true,
                ViewRestaurantLocations.shared().view(), delivery.couriers(), delivery.dispatchQueue(),
                ViewRestaurantOrderCounts.shared().view()));
    }

    // HTTP presentation shape only; ORD and DLV remain the sources of the collections.
    record MapResponse(boolean ok, List<ViewRestaurantLocations.RestaurantLocation> restaurants,
                       List<ViewDeliveryMapData.CourierLocation> couriers,
                       List<ViewDeliveryMapData.DispatchQueueLocation> dispatchQueue,
                       List<ViewRestaurantOrderCounts.RestaurantOrderCounts> orderCounts) {}
}
