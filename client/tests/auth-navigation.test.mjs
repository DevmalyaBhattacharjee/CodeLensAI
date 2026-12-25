import test from "node:test";
import assert from "node:assert/strict";
import { loginPath, safeNext } from "../lib/auth-navigation.ts";

test("preserves workspace destinations through login", () => {
  const id = "a1234567-1111-2222-3333-444444444444";
  for (const path of ["/settings", "/overview", "/dashboard", "/dashboard?tab=explore",
    "/chat/" + id, "/chat/" + id + "?session=new", "/chat/" + id + "?session=" + id]) {
    const login = new URL(loginPath(path), "https://app.example");
    assert.equal(safeNext(login.searchParams.get("next")), path);
  }
});

test("discards external, ambiguous, recursive and unknown destinations", () => {
  for (const path of [null, "", "https://example.org", "//example.org", "/\\example.org",
    "/%2fexample.org", "javascript:alert(1)", "/login", "/auth/callback", "/dashboard/../login",
    "/settings?next=//example.org", "/chat/example", "/overview\n"]) {
    assert.equal(safeNext(path), "/overview");
  }
});
