import { afterEach, describe, expect, it, vi } from "vitest";
import { jsonResponse, stubFetch } from "@/test/http";

const STACK =
  "org.hibernate.exception.SQLGrammarException: could not execute statement\n\tat com.hortifruti.Foo.bar(Foo.java:10) Caused by: java.sql.SQLSyntaxErrorException";

afterEach(() => vi.unstubAllGlobals());

async function importar(status: number, body: unknown) {
  stubFetch(async () => jsonResponse(body, status));
  const { cieloService } = await import("./cieloService");
  const file = new File(["x"], "a.xlsx");
  return cieloService.importar([file], false);
}

describe("cieloService — mensagens do backend ao usuário passam por sanitizeErrorMessage", () => {
  it("422: stack trace/exception NÃO chega à tela; usa o texto padrão", async () => {
    await expect(
      importar(422, {
        message: STACK,
        erros: [{ mensagem: STACK }, { mensagem: "Linha 3 inválida" }],
      }),
    ).rejects.toMatchObject({
      message: "Não foi possível atualizar. Nada foi alterado.",
      erros: ["Linha 3 inválida"],
    });
  });

  it("422: mensagem legível do backend é preservada", async () => {
    await expect(
      importar(422, { message: "Planilha sem a coluna Data" }),
    ).rejects.toMatchObject({
      message: "Planilha sem a coluna Data",
    });
  });

  it("409: exception vira o texto padrão", async () => {
    await expect(importar(409, { message: STACK })).rejects.toMatchObject({
      message: "Outro envio está em andamento. Tente novamente em instantes.",
    });
  });
});
