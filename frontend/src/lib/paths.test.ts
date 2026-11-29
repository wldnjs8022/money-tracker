import { describe, expect, it } from "vitest";
import { canonicalPath } from "./paths";

describe("canonicalPath", () => {
  it("drops trailing slashes from a page path", () => {
    expect(canonicalPath("/wallets/")).toBe("/wallets");
    expect(canonicalPath("/categories//")).toBe("/categories");
    expect(canonicalPath("/transactions/")).toBe("/transactions");
  });

  it("lowercases, since every route is lowercase", () => {
    expect(canonicalPath("/Wallets")).toBe("/wallets");
    expect(canonicalPath("/CATEGORIES/")).toBe("/categories");
    expect(canonicalPath("/Transactions")).toBe("/transactions");
    expect(canonicalPath("/%EA%B0%80")).toBe("/%ea%b0%80"); // percent escapes decode the same
  });

  it("leaves the root and canonical paths alone", () => {
    expect(canonicalPath("/")).toBe("/");
    expect(canonicalPath("//")).toBe("/");
    expect(canonicalPath("/stats")).toBe("/stats");
    expect(canonicalPath("")).toBe("");
  });
});
