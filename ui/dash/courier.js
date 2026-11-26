(async function () {
    const page = window.GitHungryPage;
    const dashboard = window.GitHungryDashboard;
    const identity = await page.requireSession("courier");
    if (!identity) return;

    let current = null;
    let busy = false;
    let reading = null;
    let commandVersion = 0;
    let fresh = false;
    const routes = {
        "go-on-duty": ["GO_ON_DUTY", "/api/courier/on-duty"],
        "go-off-duty": ["GO_OFF_DUTY", "/api/courier/off-duty"],
        "accept-offer": ["ACCEPT_OFFER", "/api/orders/offer/accept"],
        "decline-offer": ["DECLINE_OFFER", "/api/orders/offer/decline"],
        "confirm-pickup": ["CONFIRM_PICKUP", "/api/orders/pickup"],
        "confirm-delivery": ["CONFIRM_DELIVERY", "/api/orders/delivery"]
    };

    function buttons() {
        const state = current?.courierState;
        const allowed = {
            "go-on-duty": state === "offline" && !current?.assignment,
            "go-off-duty": state === "idle" || state === "assigned",
            "accept-offer": state === "idle" && current?.offer,
            "decline-offer": state === "idle" && current?.offer,
            "confirm-pickup": state === "assigned" && current?.assignment?.state === "ready",
            "confirm-delivery": state === "carrying" && current?.assignment?.state === "picked_up"
        };
        Object.keys(routes).forEach(function (id) {
            document.getElementById(id).disabled = busy || !fresh || !allowed[id];
        });
    }

    function show(data) {
        current = data;
        fresh = true;
        const state = data.courierState;
        document.getElementById("courier-app").querySelectorAll("[data-for]").forEach(function (node) { node.hidden = false; });
        document.getElementById("courier-app").dataset.view = state === "idle" && data.offer ? "offered" : state;
        const badge = document.getElementById("state-badge");
        badge.textContent = state;
        badge.className = "badge badge-" + state;
        document.getElementById("duty-status").textContent = data.dutyStatus === "ON_DUTY" ? "On duty" : "Off duty";
        const order = data.assignment || data.offer;
        document.getElementById("order-id").closest("section").hidden = !order;
        document.querySelector('section[data-for="offline"] .card-text').textContent = data.assignment
            ? "Your assigned order must be reassigned by an operator before you can go on duty."
            : "Go on duty to start receiving orders.";
        document.getElementById("order-id").textContent = order ? "#" + order.orderId : "-";
        document.getElementById("order-restaurant").textContent = order?.restaurantName || "-";
        const customer = document.getElementById("order-customer");
        customer.textContent = data.assignment?.customerId || "-";
        customer.closest("div").hidden = !data.assignment?.customerId;
        document.getElementById("order-items").textContent = order ? order.lines.map(function (line) {
            return line.quantity + " x " + line.itemName;
        }).join(", ") : "-";
        const orderBadge = document.getElementById("order-badge");
        orderBadge.textContent = order ? order.state.replaceAll("_", " ") : "-";
        orderBadge.className = "badge badge-" + (order?.state || "");
        buttons();
    }

    async function load(version) {
        const command = commandVersion;
        // A command refresh waits for an earlier poll, then reads again rather than reusing its stale response.
        if (reading) await reading.catch(function () {});
        if (!dashboard.isRefreshCurrent("couriers", version)) return;
        const request = window.GitHungryApi.get("/api/courier/dashboard");
        reading = request;
        try {
            const data = await request;
            if (command === commandVersion && dashboard.isRefreshCurrent("couriers", version)) show(data);
        } catch (failure) {
            if (command === commandVersion && dashboard.isRefreshCurrent("couriers", version)) {
                fresh = false;
                buttons();
            }
            throw failure;
        } finally {
            if (reading === request) reading = null;
        }
    }

    Object.entries(routes).forEach(function ([id, route]) {
        const button = document.getElementById(id);
        button.addEventListener("click", async function () {
            if (busy || button.disabled) return;
            busy = true;
            ++commandVersion;
            fresh = false;
            buttons();
            page.message("");
            try {
                const parameters = id.startsWith("confirm-") ? { "order-id": current.assignment.orderId } : {};
                await page.command(route[0], route[1], parameters, "Courier updated");
            } catch (failure) {
                // The response may have been lost after persistence; recover the actual state without claiming success.
                await dashboard.refresh(["couriers"]).catch(function () {});
                page.error(route[0], failure);
            } finally {
                busy = false;
                buttons();
            }
        });
    });
    dashboard.registerRefresh("couriers", load);
    try { await dashboard.refresh(["couriers"]); }
    catch (failure) { page.error("COURIER", failure); }
    dashboard.startPolling("couriers", "COURIER", function () { return !busy; });
})();
