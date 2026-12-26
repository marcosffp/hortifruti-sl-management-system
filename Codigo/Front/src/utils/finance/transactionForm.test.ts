import { describe, expect, it } from "vitest";
import { keepIfUnchanged } from "./transactionForm";

describe("keepIfUnchanged", () => {
  it("devolve o original (inclusive null) quando o texto não mudou", () => {
    expect(keepIfUnchanged("2606", "2606")).toBe("2606");
    expect(keepIfUnchanged("", "")).toBe("");
    expect(keepIfUnchanged("", null)).toBeNull();
    expect(keepIfUnchanged("", undefined)).toBeNull();
  });

  it("devolve o texto digitado quando mudou", () => {
    expect(keepIfUnchanged("9", "2606")).toBe("9");
    expect(keepIfUnchanged("novo", null)).toBe("novo");
    expect(keepIfUnchanged("", "2606")).toBe("");
  });

  it("é sensível a espaços: só a igualdade exata conta como 'não mexeu'", () => {
    expect(keepIfUnchanged(" 2606", "2606")).toBe(" 2606");
  });
});
