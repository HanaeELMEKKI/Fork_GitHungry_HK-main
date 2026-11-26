package application.delivery;

import domain.common.Location;
import domain.delivery.CourierOffers;
import domain.delivery.CourierProfile;
import domain.delivery.CourierState;
import domain.order.Order;
import domain.order.OrderLine;
import domain.order.OrderState;
import org.junit.jupiter.api.Test;
import technicalservices.persistence.InMemoryCourierRepository;
import technicalservices.persistence.InMemoryOrderRepository;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ViewCourierDashboardTest {
    @Test
    void projectsOnlyOwnOfferWithoutCustomerOrPricesAndDoesNotMutateState() {
        var orders = new InMemoryOrderRepository();
        var couriers = new InMemoryCourierRepository();
        var offers = new CourierOffers();
        var order = new Order(71, "customer@example.com", "Test Kitchen",
                List.of(new OrderLine("Real item", 2, 999)), OrderState.READY);
        orders.save(order);
        var courier = new CourierProfile("courier@example.com", new Location(45.5, -73.5), CourierState.IDLE);
        couriers.add(courier);
        couriers.add(new CourierProfile("other@example.com", new Location(45.6, -73.6), CourierState.IDLE));
        offers.offer(courier.courierId(), order.id());
        var query = new ViewCourierDashboard(orders, couriers, offers);
        var result = query.view(courier.courierId());
        assertEquals("idle", result.courierState());
        assertEquals("71", result.offer().orderId());
        assertEquals("Real item", result.offer().lines().get(0).itemName());
        assertNull(result.offer().customerId());
        assertNull(result.assignment());
        assertNull(query.view("other@example.com").offer());
        assertNull(query.view("missing@example.com"));
        assertEquals(courier, couriers.findByAccountEmail(courier.courierId()));
        assertEquals(order, orders.findById(order.id()));
        assertEquals(71L, offers.orderFor(courier.courierId()));
        assertThrows(UnsupportedOperationException.class, () -> result.offer().lines().clear());
    }

    @Test
    void assignedOrderShowsActualCustomerAndState() {
        var orders = new InMemoryOrderRepository();
        var couriers = new InMemoryCourierRepository();
        orders.save(new Order(72, "actual-customer@example.com", "Real Kitchen",
                List.of(new OrderLine("Real item", 1, 100)), OrderState.PICKED_UP));
        couriers.add(new CourierProfile("courier@example.com", new Location(45.5, -73.5),
                CourierState.CARRYING, 72L, List.of()));
        var result = new ViewCourierDashboard(orders, couriers, new CourierOffers()).view("courier@example.com");
        assertEquals("carrying", result.courierState());
        assertEquals("ON_DUTY", result.dutyStatus());
        assertEquals("picked_up", result.assignment().state());
        assertEquals("actual-customer@example.com", result.assignment().customerId());
        assertNull(result.offer());
    }
}
