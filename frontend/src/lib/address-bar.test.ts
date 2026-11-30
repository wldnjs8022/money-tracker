import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { createMirror, MIRROR_DELAY_MS } from "./address-bar";

describe("createMirror", () => {
  let writes: (string | null)[];
  const make = (wrote = true) => {
    writes = [];
    return createMirror(
      (id) => {
        writes.push(id);
        return wrote;
      },
      () => Date.now(),
    );
  };

  beforeEach(() => vi.useFakeTimers());
  afterEach(() => vi.useRealTimers());

  it("writes a single move at once, so leaving right after it keeps the entry on that row", () => {
    const mirror = make();
    mirror.update("a", "e1", true);
    vi.advanceTimersByTime(1000);
    mirror.update("b", "e1", true); // J
    expect(writes).toEqual(["a", "b"]);
    mirror.dispose(); // G D right away: nothing was left due
    vi.advanceTimersByTime(1000);
    expect(writes).toEqual(["a", "b"]);
  });

  it("collapses moves within the gap into one trailing write of the latest row", () => {
    const mirror = make();
    mirror.update("a", "e1", true);
    vi.advanceTimersByTime(50);
    mirror.update("b", "e1", true);
    vi.advanceTimersByTime(50);
    mirror.update("c", "e1", true);
    expect(writes).toEqual(["a"]);
    vi.advanceTimersByTime(MIRROR_DELAY_MS);
    expect(writes).toEqual(["a", "c"]);
  });

  it("holding J ends on the final row and writes at most once per gap", () => {
    const mirror = make();
    for (let i = 0; i < 300; i++) {
      mirror.update(`r${i}`, "e1", true); // 300 moves, 30 ms apart: 9 s of auto-repeat
      vi.advanceTimersByTime(30);
    }
    vi.advanceTimersByTime(MIRROR_DELAY_MS);
    expect(writes.at(-1)).toBe("r299");
    expect(writes.length).toBeLessThanOrEqual(Math.ceil((300 * 30) / MIRROR_DELAY_MS) + 1);
    expect(writes.length).toBeLessThan(100); // WebKit throws past 100 writes in 10 s
  });

  it("drops a write still due for the entry just left, and writes the new entry", () => {
    const mirror = make();
    mirror.update("a", "e1", true);
    vi.advanceTimersByTime(50);
    mirror.update("b", "e1", true); // due in 200 ms
    mirror.update("x", "e2", true); // a navigation: the router pushed e2
    vi.advanceTimersByTime(MIRROR_DELAY_MS);
    expect(writes).toEqual(["a", "x"]); // "b" never lands on e2
  });

  it("drops a write still due when the screen goes", () => {
    const mirror = make();
    mirror.update("a", "e1", true);
    mirror.update("b", "e1", true);
    mirror.dispose();
    vi.advanceTimersByTime(MIRROR_DELAY_MS * 2);
    expect(writes).toEqual(["a"]);
  });

  it("writes nothing while disabled, and catches up once enabled", () => {
    const mirror = make();
    mirror.update("a", "e1", false); // the new list is still loading
    vi.advanceTimersByTime(1000);
    expect(writes).toEqual([]);
    mirror.update("a", "e1", true);
    expect(writes).toEqual(["a"]);
  });

  it("doesn't let a write that changed nothing hold back the next one", () => {
    const mirror = make(false); // the address bar already had the id
    mirror.update("a", "e1", true);
    mirror.update("b", "e1", true);
    expect(writes).toEqual(["a", "b"]);
  });
});
