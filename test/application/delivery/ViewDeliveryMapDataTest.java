package application.delivery;

import domain.common.Location;
import domain.delivery.CourierProfile;
import domain.delivery.CourierState;
import domain.delivery.DispatchQueue;
import domain.order.Order;
import domain.order.OrderLine;
import domain.order.OrderState;
import org.junit.jupiter.api.Test;
import technicalservices.persistence.InMemoryCourierRepository;
import technicalservices.persistence.InMemoryOrderRepository;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ViewDeliveryMapDataTest {
    @Test
    void projectsTheAuthoritativeCourierIdentityLocationAssignmentAndQueue() {
        InMemoryCourierRepository couriers = new InMemoryCourierRepository();
        InMemoryOrderRepository orders = new InMemoryOrderRepository();
        DispatchQueue queue = new DispatchQueue();
        Order order = new Order(7, "customer@example.com", "Cafe",
                List.of(new OrderLine("Pita", 1, 1000)), OrderState.READY);
        orders.save(order);
        CourierProfile courier = new CourierProfile("c-1@example.com", new Location(45.5, -73.6),
                CourierState.ASSIGNED, 7L, List.of());
        couriers.add(courier);
        queue.enqueue(7);

        ViewDeliveryMapData.Snapshot snapshot = new ViewDeliveryMapData(couriers, queue, orders).view();

        assertEquals(List.of(new ViewDeliveryMapData.CourierLocation(
                "c-1@example.com", "ON_DUTY", "ASSIGNED", 45.5, -73.6, "7")), snapshot.couriers());
        assertEquals(List.of(new ViewDeliveryMapData.DispatchQueueLocation(
                "7", "Cafe", "QUEUED", null, 1)), snapshot.dispatchQueue());
        assertEquals(courier, couriers.findByAccountEmail("c-1@example.com"));
        assertThrows(UnsupportedOperationException.class, () -> snapshot.couriers().clear());
    }

    @Test
    void reflectsLocationAndStateUpdatesWithoutCreatingDuplicateMarkers() {
        InMemoryCourierRepository couriers = new InMemoryCourierRepository();
        CourierProfile original = new CourierProfile("c-1@example.com", new Location(45.50, -73.60), CourierState.OFFLINE);
        couriers.add(original);
        ViewDeliveryMapData data = new ViewDeliveryMapData(couriers, new DispatchQueue(), new InMemoryOrderRepository());

        CourierProfile updated = original.withLocation(new Location(45.51, -73.61));
        assertEquals(true, couriers.replace(original, updated));
        assertEquals(1, data.view().couriers().size());
        assertEquals("c-1@example.com", data.view().couriers().getFirst().courierId());
        assertEquals(45.51, data.view().couriers().getFirst().latitude());
        assertEquals(-73.61, data.view().couriers().getFirst().longitude());
    }
}
