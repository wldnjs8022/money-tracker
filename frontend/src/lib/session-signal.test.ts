import { describe, expect, it } from "vitest";
import { isSessionSignal, SESSION_SIGNAL_KEY, signalSessionChange } from "./session-signal";

describe("session signal", () => {
  it("writes the time under its key, so every write is a change other tabs hear", () => {
    const written = new Map<string, string>();
    const storage = { setItem: (key: string, value: string) => void written.set(key, value) };
    signalSessionChange(storage, 1_700_000_000_000);
    expect(written.get(SESSION_SIGNAL_KEY)).toBe("1700000000000");
  });

  it("does nothing when storage is blocked", () => {
    const blocked = {
      setItem: () => {
        throw new DOMException("blocked", "SecurityError");
      },
    };
    expect(() => signalSessionChange(blocked, 1)).not.toThrow();
  });

  it("does nothing when even reading localStorage throws (site data blocked)", () => {
    const had = Object.getOwnPropertyDescriptor(globalThis, "localStorage");
    Object.defineProperty(globalThis, "localStorage", {
      configurable: true,
      get() {
        throw new DOMException("Failed to read the 'localStorage' property", "SecurityError");
      },
    });
    try {
      expect(() => signalSessionChange()).not.toThrow();
    } finally {
      if (had) Object.defineProperty(globalThis, "localStorage", had);
      else delete (globalThis as { localStorage?: unknown }).localStorage;
    }
  });

  it("hears only its own key being set", () => {
    expect(isSessionSignal({ key: SESSION_SIGNAL_KEY, newValue: "1700000000000" })).toBe(true);
    expect(isSessionSignal({ key: SESSION_SIGNAL_KEY, newValue: null })).toBe(false);
    expect(isSessionSignal({ key: "mt.guestId", newValue: "x" })).toBe(false);
    expect(isSessionSignal({ key: null, newValue: null })).toBe(false); // storage cleared
  });
});
