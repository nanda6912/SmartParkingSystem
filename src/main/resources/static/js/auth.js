/**
 * Shared staff authentication utility for the Smart Parking System.
 *
 * - Holds the staff JWT in memory for the current page.
 * - Mirrors it to sessionStorage so it survives same-tab navigation between
 *   login.html and exit.html (cleared when the tab closes, never sent in URLs,
 *   never written to logs).
 * - Wraps window.fetch so every request to staff-only API paths
 *   (/api/exit/**, /api/sync/**, /api/auth/me, /api/auth/logout,
 *   /api/auth/change-password) automatically
 *   carries the Authorization: Bearer header.
 * - On HTTP 401 the token is cleared and the user is returned to login.html.
 * - On HTTP 403 the token is kept (authenticated staff lacking permission).
 */
(function () {
    "use strict";

    var STORAGE_KEY = "smartParking.staffJwt";
    var memoryToken = null;

    var STAFF_API_PATTERN = /^\/api\/(exit|sync)(\/|$)/;
    var STAFF_AUTH_PATTERN = /^\/api\/auth\/(me|logout|change-password)$/;

    function getToken() {
        if (memoryToken) {
            return memoryToken;
        }
        try {
            memoryToken = window.sessionStorage.getItem(STORAGE_KEY);
        } catch (e) {
            memoryToken = null;
        }
        return memoryToken;
    }

    function setToken(token) {
        memoryToken = token || null;
        try {
            if (token) {
                window.sessionStorage.setItem(STORAGE_KEY, token);
            } else {
                window.sessionStorage.removeItem(STORAGE_KEY);
            }
        } catch (e) {
            // Storage unavailable; in-memory token still works for this page.
        }
    }

    function clearToken() {
        memoryToken = null;
        try {
            window.sessionStorage.removeItem(STORAGE_KEY);
        } catch (e) { /* ignore */ }
    }

    function pathOf(input) {
        var url = typeof input === "string" ? input : (input && input.url) || "";
        try {
            return new URL(url, window.location.origin).pathname;
        } catch (e) {
            return url;
        }
    }

    function isStaffApi(input) {
        var path = pathOf(input);
        return STAFF_API_PATTERN.test(path) || STAFF_AUTH_PATTERN.test(path);
    }

    function buildAuthorizedRequest(input, init) {
        var token = getToken();
        if (!token) {
            return { input: input, init: init };
        }
        var headers = new Headers(
            (init && init.headers) ||
            (typeof input === "object" && input.headers) ||
            undefined
        );
        if (!headers.has("Authorization")) {
            headers.set("Authorization", "Bearer " + token);
        }
        var newInit = Object.assign({}, init || {});
        newInit.headers = headers;
        return { input: input, init: newInit };
    }

    var nativeFetch = window.fetch.bind(window);

    window.fetch = function (input, init) {
        var staffRequest = isStaffApi(input);
        var prepared = staffRequest ? buildAuthorizedRequest(input, init) : { input: input, init: init };

        return nativeFetch(prepared.input, prepared.init).then(function (response) {
            if (staffRequest && response.status === 401) {
                clearToken();
                var path = window.location.pathname;
                if (path !== "/login.html" && path !== "/login") {
                    window.location.replace("/login.html");
                }
            }
            return response;
        });
    };

    window.StaffAuth = {
        getToken: getToken,
        setToken: setToken,
        clear: clearToken,
        isAuthenticated: function () {
            return !!getToken();
        },
        logout: function () {
            var token = getToken();
            var done = function () {
                clearToken();
                window.location.replace("/login.html");
            };
            if (!token) {
                done();
                return;
            }
            nativeFetch("/api/auth/logout", {
                method: "POST",
                headers: { "Authorization": "Bearer " + token }
            }).catch(function () { /* logout is best-effort */ }).finally(done);
        }
    };
})();
