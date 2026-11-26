(function () {
    const TIMEOUT_MS = 15000;
    const INCOMPLETE = "The server returned an incomplete response. Refresh to check the current state.";

    // Field checks shared by several routes
    function string(value) { return typeof value === "string" && value.length > 0; }
    function restaurant(value) { return value && string(value.name) && string(value.status); }
    function item(value) {
        return value && string(value.id) && string(value.name) && Number.isInteger(value.priceCents)
            && value.priceCents >= 0 && ["available", "sold_out"].includes(value.status);
    }
    function order(value) {
        return value && string(value.orderId) && string(value.restaurantName) && string(value.state)
            && Array.isArray(value.lines) && value.lines.every(function (line) {
                return line && string(line.itemName) && Number.isInteger(line.quantity) && line.quantity > 0;
            });
    }
    function identity(value) {
        return value && string(value.email) && ["customer", "restaurant", "courier", "operator"].includes(value.role)
            && typeof value.restaurantName === "string";
    }
    function coordinate(value, minimum, maximum) {
        return Number.isFinite(value) && value >= minimum && value <= maximum;
    }
    function orderList(result) { return Array.isArray(result.orders) && result.orders.every(order); }
    function orderCommand(result) {
        return string(result.orderId) && string(result.state) && (result.eventId === undefined || string(result.eventId));
    }
    function okOnly(result) { return result.ok === true; }

    function mapData(result) {
        return Array.isArray(result.restaurants) && Array.isArray(result.couriers)
            && result.restaurants.every(function (entry) {
                return entry && string(entry.restaurantId) && restaurant(entry)
                    && (entry.latitude === null || coordinate(entry.latitude, -90, 90))
                    && (entry.longitude === null || coordinate(entry.longitude, -180, 180));
            }) && Array.isArray(result.dispatchQueue) && result.dispatchQueue.every(function (entry) {
                return entry && string(entry.orderId) && (entry.restaurantId === null || string(entry.restaurantId))
                    && Number.isInteger(entry.queuePosition) && entry.queuePosition > 0;
            }) && result.couriers.every(function (courier) {
                return courier && string(courier.courierId)
                    && ["ON_DUTY", "OFF_DUTY"].includes(courier.dutyStatus)
                    && ["OFFLINE", "IDLE", "ASSIGNED", "CARRYING"].includes(courier.deliveryState)
                    && coordinate(courier.latitude, -90, 90)
                    && coordinate(courier.longitude, -180, 180);
            }) && Array.isArray(result.orderCounts) && result.orderCounts.every(function (counts) {
                return counts && string(counts.restaurantId) && ["queued", "preparing", "ready"].every(function (key) {
                    return Number.isInteger(counts[key]) && counts[key] >= 0;
                });
            }) && new Set(result.orderCounts.map(function (counts) { return counts.restaurantId; })).size === result.orderCounts.length
            && result.restaurants.every(function (entry) {
                return result.orderCounts.some(function (counts) { return counts.restaurantId === entry.restaurantId; });
            });
    }

    function courierDashboard(result) {
        const deliveryOrder = function (value) {
            return value === null || (order(value) && (value.customerId === null || string(value.customerId)));
        };
        return ["offline", "idle", "assigned", "carrying"].includes(result.courierState)
            && ["ON_DUTY", "OFF_DUTY"].includes(result.dutyStatus)
            && deliveryOrder(result.offer) && deliveryOrder(result.assignment);
    }

    // Checks that a successful answer has the fields the pages use, before it is displayed or logged.
    // A route is looked up by its exact path first, then by the first prefix it starts with.
    // Routes in neither list (logout, register, ...) are not checked.
    const ROUTE_CHECKS = new Map([
        ["/api/login", function (result) { return identity(result.user); }],
        ["/api/session", function (result) { return identity(result.session); }],
        ["/api/restaurants", function (result) {
            return Array.isArray(result.restaurants) && result.restaurants.every(restaurant);
        }],
        ["/api/menus", function (result) {
            return restaurant(result.restaurant) && Array.isArray(result.items) && result.items.every(item);
        }],
        ["/api/orders/mine", orderList],
        ["/api/orders/restaurant", orderList],
        ["/api/history", function (result) { return Array.isArray(result.orders) && Array.isArray(result.ledger); }],
        ["/api/history/summary", function (result) {
            return result.summary && string(result.summary.orderId) && Array.isArray(result.summary.lines)
                && Number.isInteger(result.summary.totalCents);
        }],
        ["/api/map", mapData],
        ["/api/courier/dashboard", courierDashboard],
        ["/api/courier/on-duty", okOnly],
        ["/api/courier/off-duty", okOnly],
        ["/api/orders", orderCommand]
    ]);
    const PREFIX_CHECKS = [
        ["/api/orders/", orderCommand],
        ["/api/menus/", function (result) { return item(result.item); }],
        ["/api/restaurants/", function (result) { return restaurant(result.restaurant); }]
    ];

    function checkFor(route) {
        if (ROUTE_CHECKS.has(route)) return ROUTE_CHECKS.get(route);
        const prefix = PREFIX_CHECKS.find(function (entry) { return route.startsWith(entry[0]); });
        return prefix ? prefix[1] : function () { return true; };
    }

    async function send(path, options, signal) {
        try {
            return await fetch(path, { ...options, credentials: "same-origin", signal });
        } catch (error) {
            throw new Error("Could not reach the server. Please try again.");
        }
    }

    async function readJson(response) {
        try {
            return await response.json();
        } catch (error) {
            const failure = new Error("The server returned an unreadable response (HTTP " + response.status + ").");
            failure.status = response.status;
            throw failure;
        }
    }

    // The server's error messages, or a message based on the HTTP status when there are none
    function requestFailure(response, result) {
        const messages = Array.isArray(result?.errors) ? result.errors
            .filter(function (error) { return error && typeof error.message === "string"; })
            .map(function (error) { return error.message; }) : [];
        const fallback = response.status === 401 ? "Please log in again."
            : response.status === 403 ? "This action is not allowed for your account."
            : "The request failed (HTTP " + response.status + ").";
        const failure = new Error(messages.join("\n") || fallback);
        failure.status = response.status;
        return failure;
    }

    async function request(path, options) {
        const controller = new AbortController();
        const timeout = setTimeout(function () { controller.abort(); }, TIMEOUT_MS);
        try {
            const response = await send(path, options, controller.signal);
            const result = await readJson(response);
            if (!response.ok || !result || result.ok !== true) throw requestFailure(response, result);
            if (!checkFor(path.split("?")[0])(result)) throw new Error(INCOMPLETE);
            return result;
        } finally {
            clearTimeout(timeout);
        }
    }

    window.GitHungryApi = {
        get: function (path, parameters) {
            const query = new URLSearchParams(parameters).toString();
            return request(path + (query ? "?" + query : ""), { method: "GET", cache: "no-store" });
        },
        post: function (path, parameters) {
            return request(path, { method: "POST", body: new URLSearchParams(parameters) });
        }
    };
})();
