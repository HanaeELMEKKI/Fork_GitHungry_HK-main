(async function () {
    const page = window.GitHungryPage;
    const dashboard = window.GitHungryDashboard;
    const identity = await page.requireSession("operator");
    if (!identity) return;
    let busy = false;
    let reading = null;
    let commandVersion = 0;
    let fresh = false;
    const resetButton = document.getElementById("reset-btn");
    const rows = document.getElementById("restaurant-rows");
    const deliveries = document.getElementById("stalled-rows");
    const eligibleOrders = new Set();

    function buttons() {
        if (!dashboard.isRefreshCurrent("restaurants")) return;
        resetButton.disabled = busy;
        rows.querySelectorAll("button").forEach(function (button) { button.disabled = busy || !fresh; });
        deliveries.querySelectorAll("button").forEach(function (button) { button.disabled = busy || !fresh; });
    }
    async function load(version) {
        const command = commandVersion;
        if (reading) await reading.catch(function () {});
        if (command !== commandVersion || !dashboard.isRefreshCurrent("restaurants", version)) return;
        fresh = false;
        eligibleOrders.clear();
        buttons();
        // Apply both authorized read models together; a partial failure must not enable stale actions.
        const request = Promise.allSettled([
            window.GitHungryApi.get("/api/map"), window.GitHungryApi.get("/api/history")
        ]);
        reading = request;
        try {
            const results = await request;
            if (command !== commandVersion || !dashboard.isRefreshCurrent("restaurants", version)) return;
            const failure = results.find(function (result) { return result.status === "rejected"; });
            if (failure) throw failure.reason;
            const data = results[0].value;
            const history = results[1].value;
            rows.replaceChildren();
            data.restaurants.forEach(function (restaurant) {
                const row = page.element("tr");
                const state = restaurant.status.toLowerCase();
                const status = page.element("td");
                status.appendChild(page.element("span", "badge badge-" + state, state));
                const count = data.dispatchQueue.filter(function (entry) { return entry.restaurantId === restaurant.restaurantId; }).length;
                const cell = page.element("td", "actions");
                const button = page.element("button", state === "open" ? "pause-btn" : "action-btn", state === "open" ? "Pause" : "Reopen");
                button.type = "button";
                button.disabled = true;
                button.dataset.action = state === "open" ? "pause" : "reopen";
                button.dataset.restaurant = restaurant.name;
                cell.appendChild(button);
                row.append(page.element("td", "", restaurant.name), status, page.element("td", "", count), cell);
                rows.appendChild(row);
            });
            if (!data.restaurants.length) {
                const row = page.element("tr");
                const cell = page.element("td", "empty-msg", "No restaurants available.");
                cell.colSpan = 4;
                row.appendChild(cell); rows.appendChild(row);
            }
            deliveries.replaceChildren();
            const queuedIds = new Set(data.dispatchQueue.map(function (entry) { return String(entry.orderId); }));
            data.dispatchQueue.forEach(function (entry) {
                const row = page.element("tr");
                const restaurant = data.restaurants.find(function (value) { return value.restaurantId === entry.restaurantId; });
                const status = entry.queueStatus === "QUEUED" ? "Awaiting dispatch" : entry.queueStatus?.replaceAll("_", " ") || "-";
                row.append(page.element("td", "", "#" + entry.orderId), page.element("td", "", restaurant?.name || entry.restaurantId || "-"),
                    page.element("td", "", status), page.element("td", "", "-"),
                    page.element("td", "", entry.queuePosition), page.element("td", "actions", "-"));
                deliveries.appendChild(row);
            });
            const orders = new Map(history.orders.map(function (order) { return [String(order.orderId), order]; }));
            data.couriers.forEach(function (courier) {
                const orderId = String(courier.assignedOrderId);
                const order = orders.get(orderId);
                if (courier.deliveryState !== "OFFLINE" || !order || order.state.toLowerCase() !== "ready"
                        || queuedIds.has(orderId) || eligibleOrders.has(orderId)) return;
                eligibleOrders.add(orderId);
                const row = page.element("tr");
                const action = page.element("td", "actions");
                const button = page.element("button", "cancel-btn", "Reassign");
                button.type = "button";
                button.disabled = true;
                button.dataset.orderId = orderId;
                button.dataset.action = "reassign";
                action.appendChild(button);
                row.append(page.element("td", "", "#" + orderId), page.element("td", "", order.restaurantName),
                    page.element("td", "", "Ready / stalled"), page.element("td", "", courier.courierId + " (offline)"),
                    page.element("td", "", "-"), action);
                deliveries.appendChild(row);
            });
            document.getElementById("stalled-empty").hidden = deliveries.children.length > 0;
            fresh = true;
            buttons();
        } finally {
            if (reading === request) reading = null;
        }
    }
    async function run(action, path, parameters) {
        if (busy || !dashboard.isRefreshCurrent("restaurants")) return;
        busy = true; ++commandVersion; fresh = false; buttons(); page.message("");
        let confirmed = false;
        try {
            const description = action === "RESET" ? "Simulator restored to its initial state"
                : action === "REASSIGN_ORDER" ? "Reassignment confirmed for order #" + parameters["order-id"] : "Restaurant updated";
            await page.command(action, path, parameters, description);
            confirmed = true;
            if (action === "REASSIGN_ORDER") await dashboard.refresh(["restaurants"]);
            if (action === "RESET" && dashboard.isRefreshCurrent("restaurants")) {
                document.querySelector(".reset-box").open = false;
                page.message("The simulator is back to its initial state.");
            }
        } catch (failure) {
            if (!confirmed) await dashboard.refresh(["restaurants"]).catch(function () {});
            if (dashboard.isRefreshCurrent("restaurants")) page.error(confirmed ? "OPERATOR_REFRESH" : action, failure);
        } finally { busy = false; buttons(); }
    }
    rows.addEventListener("click", function (event) {
        const button = event.target.closest("button[data-action]");
        if (!button || button.disabled || !fresh) return;
        return run(button.dataset.action.toUpperCase() + "_RESTAURANT", "/api/restaurants/" + button.dataset.action,
            { "restaurant-name": button.dataset.restaurant });
    });
    deliveries.addEventListener("click", function (event) {
        const button = event.target.closest('button[data-action="reassign"]');
        if (!button || button.disabled || !fresh || !eligibleOrders.has(button.dataset.orderId)) return;
        return run("REASSIGN_ORDER", "/api/orders/reassign", { "order-id": button.dataset.orderId });
    });
    resetButton.addEventListener("click", function () {
        if (!resetButton.disabled) return run("RESET", "/api/reset", {});
    });
    dashboard.registerRefresh("restaurants", load);
    try { await dashboard.refresh(["restaurants"]); }
    catch (failure) { if (dashboard.isRefreshCurrent("restaurants")) page.error("OPERATOR", failure); }
    if (!dashboard.isRefreshCurrent("restaurants")) return;
    buttons();
    dashboard.startPolling("restaurants", "OPERATOR", function () { return !busy; });
})();
