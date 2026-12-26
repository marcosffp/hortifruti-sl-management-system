import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { isInvalidResponseError } from "@/utils/common/httpError";
import {
  downloadBlob,
  MIME_TYPES,
  OBJECT_URL_REVOKE_DELAY_MS,
  printInNewWindow,
  sanitizeFilename,
} from "./fileDownload";

let createObjectURL: ReturnType<typeof vi.fn>;
let revokeObjectURL: ReturnType<typeof vi.fn>;
let clicked: Array<{ download: string; href: string; inDom: boolean }>;
let createdBlobs: Blob[];

beforeEach(() => {
  vi.useFakeTimers();
  createdBlobs = [];
  createObjectURL = vi.fn((blob: Blob) => {
    createdBlobs.push(blob);
    return `blob:fake/${createdBlobs.length}`;
  });
  revokeObjectURL = vi.fn();
  vi.stubGlobal("URL", { createObjectURL, revokeObjectURL });

  clicked = [];
  vi.spyOn(HTMLAnchorElement.prototype, "click").mockImplementation(function (
    this: HTMLAnchorElement,
  ) {
    clicked.push({
      download: this.download,
      href: this.href,
      inDom: document.body.contains(this),
    });
  });
});

afterEach(() => {
  vi.useRealTimers();
});

/** `Blob.text()` não existe no jsdom: lê o conteúdo com FileReader. */
function readText(blob: Blob): Promise<string> {
  return new Promise((resolve, reject) => {
    const reader = new FileReader();
    reader.onload = () => resolve(String(reader.result));
    reader.onerror = () => reject(reader.error);
    reader.readAsText(blob);
  });
}

const pdf = () => new Blob(["%PDF-1.4"], { type: "application/pdf" });

describe("downloadBlob — formatos", () => {
  it.each([
    ["PDF", "NF-123.pdf", MIME_TYPES.pdf],
    ["XML fiscal", "NF-123.xml", MIME_TYPES.xml],
    ["Excel", "relatorio.xlsx", MIME_TYPES.xlsx],
    ["ZIP", "relatorio.zip", MIME_TYPES.zip],
    ["CSV", "tabela.csv", MIME_TYPES.csv],
  ])("%s: nome do arquivo e clique", (_label, filename, mimeType) => {
    downloadBlob(new Blob(["conteudo"], { type: mimeType }), filename, {
      mimeType,
    });

    expect(clicked).toHaveLength(1);
    expect(clicked[0].download).toBe(filename);
    expect(clicked[0].href).toBe("blob:fake/1");
  });

  it("o <a> está no DOM durante o clique (Firefox exige) e é removido depois", () => {
    downloadBlob(pdf(), "a.pdf");

    expect(clicked[0].inDom).toBe(true);
    expect(document.querySelector("a[download]")).toBeNull();
  });
});

describe("downloadBlob — MIME type", () => {
  it("reempacota para o tipo informado quando o servidor mandou outro, sem alterar os bytes", async () => {
    const original = new Blob(["<NFe/>"], { type: "text/xml" });

    downloadBlob(original, "NF-1.xml", { mimeType: MIME_TYPES.xml });

    const sent = createdBlobs[0];
    expect(sent.type).toBe("application/xml");
    vi.useRealTimers(); // FileReader do jsdom depende de timers reais
    expect(await readText(sent)).toBe("<NFe/>"); // conteúdo fiscal intacto
  });

  it("não reempacota quando o tipo já confere", () => {
    const original = pdf();

    downloadBlob(original, "a.pdf", { mimeType: MIME_TYPES.pdf });

    expect(createdBlobs[0]).toBe(original);
  });

  it("sem mimeType informado, usa o blob como veio", () => {
    const original = new Blob(["x"], { type: "application/octet-stream" });

    downloadBlob(original, "a.bin");

    expect(createdBlobs[0]).toBe(original);
  });
});

describe("downloadBlob — resposta vazia", () => {
  it("blob de 0 bytes lança InvalidResponseError e não cria URL nem clica", () => {
    let error: unknown;
    try {
      downloadBlob(new Blob([]), "vazio.pdf");
    } catch (e) {
      error = e;
    }

    expect(isInvalidResponseError(error)).toBe(true);
    expect(createObjectURL).not.toHaveBeenCalled();
    expect(clicked).toHaveLength(0);
  });

  it("blob ausente também é recusado", () => {
    expect(() => downloadBlob(undefined as unknown as Blob, "x.pdf")).toThrow(
      /vazio/i,
    );
  });
});

describe("downloadBlob — nome do arquivo", () => {
  it.each([
    ["relatorio_12/2026.xlsx", "relatorio_12_2026.xlsx"],
    ["a\\b:c*d?.pdf", "a_b_c_d_.pdf"],
    ["../../etc/passwd", ".._.._etc_passwd"],
    ["  espaço   duplo.pdf ", "espaço duplo.pdf"],
    ["NF-123.pdf", "NF-123.pdf"],
    ["", "arquivo"],
    ["..", "arquivo"],
  ])("%j -> %j", (input, expected) => {
    expect(sanitizeFilename(input)).toBe(expected);
  });

  it("aplica a sanitização no download", () => {
    downloadBlob(pdf(), "HORTIFRUTI_11/2026.pdf");

    expect(clicked[0].download).toBe("HORTIFRUTI_11_2026.pdf");
  });
});

describe("downloadBlob — limpeza de recursos", () => {
  it("revoga a Object URL (adiado, para não cancelar downloads grandes)", () => {
    downloadBlob(pdf(), "a.pdf");

    expect(revokeObjectURL).not.toHaveBeenCalled(); // ainda disponível para o navegador ler
    vi.advanceTimersByTime(OBJECT_URL_REVOKE_DELAY_MS - 1);
    expect(revokeObjectURL).not.toHaveBeenCalled();
    vi.advanceTimersByTime(1);
    expect(revokeObjectURL).toHaveBeenCalledTimes(1);
    expect(revokeObjectURL).toHaveBeenCalledWith("blob:fake/1");
  });

  it("revoga mesmo quando o clique falha, e remove o <a>", () => {
    vi.mocked(HTMLAnchorElement.prototype.click).mockImplementation(() => {
      throw new Error("bloqueado");
    });

    expect(() => downloadBlob(pdf(), "a.pdf")).toThrow("bloqueado");
    vi.advanceTimersByTime(OBJECT_URL_REVOKE_DELAY_MS);

    expect(revokeObjectURL).toHaveBeenCalledTimes(1);
    expect(document.querySelector("a[download]")).toBeNull();
  });

  it("cada download tem sua própria URL e sua própria revogação", () => {
    downloadBlob(pdf(), "a.pdf");
    downloadBlob(pdf(), "b.pdf");
    vi.advanceTimersByTime(OBJECT_URL_REVOKE_DELAY_MS);

    expect(revokeObjectURL.mock.calls.map((c) => c[0])).toEqual([
      "blob:fake/1",
      "blob:fake/2",
    ]);
  });

  it("arquivo grande: o conteúdo passa direto, sem cópia nem leitura em memória", () => {
    const big = new Blob([new Uint8Array(5 * 1024 * 1024)], {
      type: "application/pdf",
    });

    downloadBlob(big, "grande.pdf", { mimeType: MIME_TYPES.pdf });

    expect(createdBlobs[0]).toBe(big);
    expect(clicked).toHaveLength(1);
  });
});

describe("printInNewWindow — fluxo de impressão", () => {
  it("abre o PDF em nova aba e imprime quando carregar", () => {
    const print = vi.fn();
    const fakeWindow = { onload: null as null | (() => void), print };
    const open = vi
      .spyOn(window, "open")
      .mockReturnValue(fakeWindow as unknown as Window);

    const ok = printInNewWindow("blob:fake/9");

    expect(ok).toBe(true);
    expect(open).toHaveBeenCalledWith("blob:fake/9", "_blank");
    expect(print).not.toHaveBeenCalled(); // só depois de carregar
    fakeWindow.onload?.();
    expect(print).toHaveBeenCalledTimes(1);
  });

  it("pop-up bloqueado: devolve false para o chamador avisar o usuário", () => {
    vi.spyOn(window, "open").mockReturnValue(null);

    expect(printInNewWindow("blob:fake/9")).toBe(false);
  });
});
