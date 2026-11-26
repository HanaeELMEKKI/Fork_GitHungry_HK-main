(function () {
    const api = window.GitHungryApi;
    // DASH-only refresh coordination.  Views register their existing application-API
    // readers; this module never owns domain data or changes application state.
    const refreshers = new Map();
    const refreshVersions = new Map();
    let refreshSequence = 0;
    let active = true;
    const pollers = new Map();

    function registerRefresh(key, reader) {
        refreshers.set(key, reader);
        return function () { refreshers.delete(key); };
    }

    function isRefreshCurrent(key, version) {
        return active && (version === undefined || refreshVersions.get(key) === version);
    }

    async function refresh(keys) {
        if (!active) return;
        const uniqueKeys = [...new Set(keys)];
        const work = uniqueKeys.map(async function (key) {
            const reader = refreshers.get(key);
            if (!reader) return;
            const version = ++refreshSequence;
            refreshVersions.set(key, version);
            await reader(version);
        });
        const outcomes = await Promise.allSettled(work);
        const failures = outcomes.filter(function (outcome) { return outcome.status === "rejected"; });
        if (failures.length) throw failures[0].reason;
    }

    function affectedData(path) {
        if (path === "/api/reset") return ["restaurants", "orders", "couriers", "map", "history"];
        if (path.startsWith("/api/courier/")) return ["couriers", "map", "history"];
        if (path === "/api/orders" || path.startsWith("/api/orders/")) {
            // Delivery and map readers can register these keys when those application
            // interfaces are present. ORD remains the owner of the workflow.
            return ["orders", "couriers", "map", "history"];
        }
        if (path.startsWith("/api/restaurants/")) return ["restaurants", "orders", "map"];
        return [];
    }

    function home(role) {
        return { customer: "restaurants.html", restaurant: "restaurant-orders.html",
            courier: "courier.html", operator: "operator.html" }[role] || null;
    }

    function message(text) {
        const area = document.getElementById("page-message");
        area.textContent = text;
        area.hidden = !text;
    }

    function error(action, failure) {
        message(failure.message);
        window.GitHungryConsole?.logError(action, failure.message);
        if (failure.status === 401) {
            active = false;
            pollers.forEach(function (stop) { stop(); });
            window.location.assign("login.html");
        }
    }

    async function requireSession(role) {
        try {
            const result = await api.get("/api/session");
            const identity = result.session;
            if (!identity || typeof identity.email !== "string" || typeof identity.role !== "string"
                    || (identity.role === "restaurant" && !identity.restaurantName)) {
                throw new Error("The server returned an invalid session response.");
            }
            if (identity.role !== role) {
                window.location.assign(home(identity.role) || "login.html");
                return null;
            }
            document.querySelector(".user-info span").textContent = role === "restaurant" ? identity.restaurantName : identity.email;
            return identity;
        } catch (failure) {
            error("SESSION", failure);
            return null;
        }
    }

    document.querySelectorAll(".logout-link").forEach(function (link) {
        let pending = false;
        link.addEventListener("click", async function (event) {
            event.preventDefault();
            if (pending) return;
            pending = true;
            window.GitHungryConsole?.logCommand("LOGOUT");
            try {
                await api.post("/api/logout");
                window.GitHungryConsole?.logSuccess("LOGOUT", "Logged out");
                window.location.assign("login.html");
            } catch (failure) {
                error("LOGOUT", failure);
            } finally {
                pending = false;
            }
        });
    });

    // Small DOM helpers shared by the protected pages. Server text is always assigned as text.
    function element(tag, className, text) {
        const node = document.createElement(tag);
        node.className = className || "";
        if (text !== undefined) node.textContent = text;
        return node;
    }

    function money(cents) {
        return Math.floor(cents / 100) + "." + String(cents % 100).padStart(2, "0");
    }

    async function command(action, path, parameters, description) {
        window.GitHungryConsole?.logCommand(action);
        const result = await api.post(path, parameters);
        window.GitHungryConsole?.logSuccess(action, description, { orderId: result.orderId, eventId: result.eventId });
        try {
            await refresh(affectedData(path));
        } catch (failure) {
            // The command has succeeded. Keep that result visible while recording a
            // refresh problem so a later refresh can recover the view.
            window.GitHungryConsole?.logError("DASH_REFRESH", failure.message);
            message("The command succeeded, but the latest data could not be loaded. " + failure.message);
        }
        return result;
    }

    // One delayed read at a time per page, at most once every five seconds after completion.
    function startPolling(key, action, available = function () { return true; }) {
        pollers.get(key)?.();
        let timer;
        let stopped = false;
        let lastError = "";
        function stop() { stopped = true; clearTimeout(timer); }
        async function tick() {
            if (stopped || !active) return;
            if (!document.hidden && available()) {
                try {
                    await refresh([key]);
                    if (lastError) message("");
                    lastError = "";
                } catch (failure) {
                    if (active && failure.message !== lastError) error(action, failure);
                    lastError = failure.message;
                }
            }
            if (!stopped && active) timer = setTimeout(tick, 5000);
        }
        pollers.set(key, stop);
        timer = setTimeout(tick, 5000);
        return stop;
    }
    window.addEventListener("pagehide", function () {
        active = false;
        pollers.forEach(function (stop) { stop(); });
    });
    window.addEventListener("pageshow", function (event) {
        if (event.persisted) window.location.reload();
    });
    window.GitHungryDashboard = { registerRefresh, refresh, isRefreshCurrent, startPolling };
    window.GitHungryPage = { home, requireSession, message, error, element, money, command };
})();
