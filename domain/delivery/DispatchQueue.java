package domain.delivery;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

// FIFO membership and de-duplication are DLV domain rules.
public final class DispatchQueue {
    private final Set<Long> orderIds = new LinkedHashSet<>();
    public synchronized boolean enqueue(long orderId) { return orderIds.add(orderId); }
    public synchronized boolean remove(long orderId) { return orderIds.remove(orderId); }
    public synchronized boolean contains(long orderId) { return orderIds.contains(orderId); }
    public synchronized List<Long> orderIds() { return List.copyOf(orderIds); }
    // Empties the queue, used by the simulator reset
    public synchronized void clear() { orderIds.clear(); }
}
