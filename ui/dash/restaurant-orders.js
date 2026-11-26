(async function () {
    const page = window.GitHungryPage;
    const api = window.GitHungryApi;
    const identity = await page.requireSession("restaurant");
    if (!identity) return;
    const board = document.querySelector(".board");
    const refresh = document.getElementById("refresh-orders");
    const pause = document.getElementById("pause-btn");
    let busy = false;
    let restaurant;
    const actions = { accept: "ACCEPT_ORDER", reject: "REJECT_ORDER", prepare: "START_PREPARING", ready: "MARK_READY" };
    document.getElementById("restaurant-name").textContent = identity.restaurantName;

    function showStatus(value) {
        restaurant = value;
        const badge = document.getElementById("status-badge");
        badge.textContent = value.status;
        badge.className = "badge badge-" + value.status;
        pause.hidden = value.status !== "open";
        pause.disabled = busy || value.status !== "open";
        document.getElementById("pause-banner").hidden = value.status !== "paused";
    }

    function card(order) {
        const node = page.element("article", "order-card");
        const top = page.element("div", "order-top");
        top.append(page.element("span", "order-id", "Order #" + order.orderId),
            page.element("span", "badge badge-" + order.state, order.state));
        node.append(top, page.element("p", "order-lines", order.lines.map(function (line) {
            return line.quantity + " x " + line.itemName;
        }).join(", ")));
        if (order.rejectionReason) node.appendChild(page.element("p", "order-lines", "Reason: " + order.rejectionReason));
        const buttons = page.element("div", "card-buttons");
        function action(name, title, parent) {
            const button = page.element("button", "action-btn", title);
            button.type = "button";
            button.dataset.action = name;
            button.dataset.orderId = order.orderId;
            parent.appendChild(button);
        }
        if (order.state === "placed") {
            action("accept", "Accept", buttons);
            const rejection = page.element("details", "reject-box");
            const reason = page.element("textarea");
            reason.rows = 2;
            reason.placeholder = "Reason for rejecting (required)";
            reason.setAttribute("aria-label", "Rejection reason for order " + order.orderId);
            rejection.append(page.element("summary", "", "Reject"), reason);
            action("reject", "Confirm reject", rejection);
            buttons.appendChild(rejection);
        } else if (order.state === "accepted") action("prepare", "Start preparing", buttons);
        else if (order.state === "preparing") action("ready", "Mark ready", buttons);
        node.appendChild(buttons);
        return node;
    }

    async function loadOrders(version) {
        const result = await api.get("/api/orders/restaurant");
        if (!Array.isArray(result.orders)) throw new Error("The server returned an invalid order list.");
        if (!window.GitHungryDashboard.isRefreshCurrent("orders", version)) return;
        for (const state of ["placed", "accepted", "preparing", "ready"]) {
            const column = board.querySelector('[data-state="' + state + '"]');
            const orders = result.orders.filter(function (order) { return order.state === state; });
            column.querySelector(".count").textContent = String(orders.length);
            column.querySelector(".column-orders").replaceChildren(...(orders.length ? orders.map(card)
                : [page.element("p", "empty-msg", "No orders.")]));
        }
        const past = result.orders.filter(function (order) { return order.state === "rejected" || order.state === "cancelled"; });
        document.getElementById("past-orders").hidden = past.length === 0;
        document.getElementById("terminal-orders").replaceChildren(...past.map(card));
    }

    async function loadRestaurant(version) {
        const menu = await api.get("/api/menus", { "restaurant-name": identity.restaurantName });
        if (!menu.restaurant) throw new Error("The server returned an invalid restaurant status.");
        if (!window.GitHungryDashboard.isRefreshCurrent("restaurants", version)) return;
        showStatus(menu.restaurant);
    }

    window.GitHungryDashboard.registerRefresh("orders", loadOrders);
    window.GitHungryDashboard.registerRefresh("restaurants", loadRestaurant);

    async function run(button) {
        if (busy) return;
        const action = button?.dataset.action;
        const parameters = button ? { "order-id": button.dataset.orderId } : null;
        if (action === "reject") {
            parameters.reason = button.closest(".order-card").querySelector("textarea").value.trim();
            if (!parameters.reason) {
                page.error(actions.reject, new Error("Enter a reason before rejecting the order."));
                return;
            }
        }
        busy = true;
        refresh.disabled = true;
        pause.disabled = true;
        board.querySelectorAll("button").forEach(function (node) { node.disabled = true; });
        try {
            if (button) {
                const result = await page.command(actions[action], "/api/orders/" + action, parameters, "Order updated");
                page.message("Order #" + result.orderId + ": " + result.state);
            } else {
                page.message("Loading orders...");
                await loadRestaurant();
                await loadOrders();
                page.message("");
            }
        } catch (failure) {
            page.error(actions[action] || "VIEW_RESTAURANT_ORDERS", failure);
        } finally {
            busy = false;
            refresh.disabled = false;
            pause.disabled = !restaurant || restaurant.status !== "open";
            board.querySelectorAll("button").forEach(function (node) { node.disabled = false; });
        }
    }

    board.addEventListener("click", function (event) {
        const button = event.target.closest("button[data-action]");
        if (button) return run(button);
    });
    refresh.addEventListener("click", function () { return run(null); });
    pause.addEventListener("click", async function () {
        if (busy || !restaurant || restaurant.status !== "open") return;
        busy = true;
        pause.disabled = true;
        refresh.disabled = true;
        board.querySelectorAll("button").forEach(function (node) { node.disabled = true; });
        try {
            const result = await page.command("PAUSE_RESTAURANT", "/api/restaurants/pause",
                { "restaurant-name": identity.restaurantName }, "Restaurant paused");
            if (!result.restaurant) throw new Error("The server returned an invalid restaurant status.");
            showStatus(result.restaurant);
            page.message("New orders are paused. Reopening requires an operator.");
        } catch (failure) {
            page.error("PAUSE_RESTAURANT", failure);
        } finally {
            busy = false;
            refresh.disabled = false;
            pause.disabled = restaurant.status !== "open";
            board.querySelectorAll("button").forEach(function (node) { node.disabled = false; });
        }
    });
    await run(null);
})();
