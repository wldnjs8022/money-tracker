import { describe, expect, it } from "vitest";
import { randomUuid } from "./uuid";

const V4 = /^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/;

describe("randomUuid", () => {
  it("uses crypto.randomUUID where the browser has it", () => {
    expect(randomUuid({ getRandomValues: crypto.getRandomValues.bind(crypto), randomUUID: () => "from-random-uuid" })).toBe(
      "from-random-uuid",
    );
  });

  it("builds a version-4 UUID from random bytes on an insecure origin", () => {
    const insecure = { getRandomValues: crypto.getRandomValues.bind(crypto) };
    const ids = Array.from({ length: 200 }, () => randomUuid(insecure));
    for (const id of ids) expect(id).toMatch(V4);
    expect(new Set(ids).size).toBe(ids.length);
  });

  it("sets the version and variant bits whatever the bytes are", () => {
    const fill = (value: number) => ({
      getRandomValues: <T extends ArrayBufferView | null>(array: T) => {
        if (array instanceof Uint8Array) array.fill(value);
        return array;
      },
    });
    expect(randomUuid(fill(0xff))).toBe("ffffffff-ffff-4fff-bfff-ffffffffffff");
    expect(randomUuid(fill(0x00))).toBe("00000000-0000-4000-8000-000000000000");
  });
});
