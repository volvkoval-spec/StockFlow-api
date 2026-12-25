"""Local Compose integration test. Leaves a disabled synthetic operator for audit."""
import http.cookiejar
import json
import os
import secrets
import urllib.error
import urllib.request

base = "http://127.0.0.1:" + os.getenv("APP_PORT", "18080") + "/api/v1/"
admin = {"login": "admin", "password": os.environ["SEED_PASSWORD"]}
operator = {"login": "t01_" + secrets.token_hex(5), "password": secrets.token_hex(18), "role": "OPERATOR"}


class Client:
    def __init__(self):
        self.jar = http.cookiejar.CookieJar()
        self.http = urllib.request.build_opener(urllib.request.HTTPCookieProcessor(self.jar))

    def call(self, method, path, expected, body=None, csrf=True, key=None):
        headers = {"Content-Type": "application/json"}
        if key:
            headers["Idempotency-Key"] = str(key)
        if method != "GET" and csrf:
            headers["X-CSRF-TOKEN"] = self.call("GET", "csrf", 200)["token"]
        data = json.dumps(body).encode() if body else None
        request = urllib.request.Request(base + path, data, headers, method=method)
        try:
            response = self.http.open(request, timeout=10)
        except urllib.error.HTTPError as error:
            response = error
        with response:
            if expected is None:
                return response.status, json.loads(response.read())
            assert response.status == expected, (method, path, expected, response.status)
            raw = response.read()
            assert b"password" not in raw.lower()
            return json.loads(raw) if raw else None


if __name__ == '__main__':
    a, b = Client(), Client()
    a.call("GET", "session", 401)
    a.call("GET", "users", 401)
    a.call("POST", "session", 403, admin, csrf=False)
    a.call("POST", "session", 401, dict(admin, password=secrets.token_hex(15)))
    old = next(iter(a.jar)).value
    user = a.call("POST", "session", 200, admin)
    assert user["role"] == "ADMIN" and old != next(iter(a.jar)).value
    a.call("PATCH", f"users/{user['id']}", 403, {"active": False})
    created = a.call("POST", "users", 201, operator)
    path = f"users/{created['id']}"
    assert created in a.call("GET", "users", 200)
    a.call("POST", "users", 409, operator)
    b.call("POST", "session", 200, operator)
    b.call("GET", "users", 403)
    b.call("POST", "users", 403, operator)
    b.call("PATCH", path, 403, {"role": "ADMIN"})
    a.call("PATCH", path, 403, {"active": False}, csrf=False)
    a.call("PATCH", path, 200, {"role": "ADMIN"})
    b.call("GET", "session", 401)
    a.call("PATCH", path, 200, {"role": "OPERATOR"})
    b.call("POST", "session", 200, operator)
    a.call("PATCH", path, 200, {"active": False})
    b.call("GET", "session", 401)
    b.call("POST", "session", 401, operator)
    a.call("DELETE", "session", 204)
    a.call("GET", "session", 401)
    a.call("POST", "session", 200, admin)
    a.call("DELETE", "session", 204)
    print("T01 API OK")
