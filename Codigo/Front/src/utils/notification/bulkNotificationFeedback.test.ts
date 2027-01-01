import { describe, expect, it } from "vitest";
import type {
  BulkNotificationResponse,
  RecipientResult,
} from "@/services/notification/bulkNotificationService";
import {
  describeBulkFeedback,
  resolveBulkUiAction,
} from "./bulkNotificationFeedback";

function response(results: RecipientResult[]): BulkNotificationResponse {
  const of = (o: RecipientResult["outcome"]) =>
    results.filter((r) => r.outcome === o);
  return {
    success: of("sent").length > 0,
    message: "",
    totalSent: of("sent").length,
    totalFailed: of("failed").length,
    failedRecipients: of("failed").map((r) => r.recipient),
    totalUncertain: of("uncertain").length,
    uncertainRecipients: of("uncertain").map((r) => r.recipient),
    notAttemptedRecipients: of("notAttempted").map((r) => r.recipient),
    results,
  };
}

const r = (
  id: number,
  outcome: RecipientResult["outcome"],
  extra: Partial<RecipientResult> = {},
): RecipientResult => ({
  recipient: `Cliente ID: ${id}`,
  clientId: id,
  outcome,
  ...extra,
});
const names = (_: string, id?: number) => `Cliente ${id}`;

describe("describeBulkFeedback", () => {
  it("tudo enviado: sem avisos", () => {
    expect(describeBulkFeedback(response([r(1, "sent")]), names)).toEqual({});
  });

  it("incerto: cita os nomes, diz que pode ter sido entregue e manda verificar (nunca reenviar)", () => {
    const f = describeBulkFeedback(
      response([r(1, "uncertain"), r(2, "sent")]),
      names,
    );
    expect(f.uncertain).toContain("Cliente 1");
    expect(f.uncertain).not.toContain("Cliente 2");
    expect(f.uncertain).toMatch(/pode ter sido entregue/i);
    expect(f.uncertain).toMatch(/verifique/i);
    expect(f.uncertain).not.toMatch(/falha/i);
    expect(f.failed).toBeUndefined();
  });

  it("falha confirmada é dita como confirmada e não mistura o incerto", () => {
    const f = describeBulkFeedback(
      response([r(1, "failed"), r(2, "uncertain")]),
      names,
    );
    expect(f.failed).toBe("Falha confirmada ao enviar para: Cliente 1");
    expect(f.failed).not.toContain("Cliente 2");
    expect(f.uncertain).toContain("Cliente 2");
  });

  it("entrega parcial avisa qual canal já saiu", () => {
    const f = describeBulkFeedback(
      response([r(1, "failed", { deliveredChannels: ["EMAIL"] })]),
      names,
    );
    expect(f.partialDelivery).toMatch(/Cliente 1: já entregue por EMAIL/);
    expect(f.partialDelivery).toMatch(/não reenvie/i);
  });

  it("não tentados são listados à parte", () => {
    const f = describeBulkFeedback(response([r(1, "notAttempted")]), names);
    expect(f.notAttempted).toContain("Cliente 1");
    expect(f.failed).toBeUndefined();
  });

  it("sem função de nomes usa o rótulo do serviço", () => {
    expect(
      describeBulkFeedback(response([r(7, "uncertain")])).uncertain,
    ).toContain("Cliente ID: 7");
  });
});

describe("resolveBulkUiAction — decisão única de apresentação", () => {
  it("tudo enviado -> success (conclui o formulário)", () => {
    expect(resolveBulkUiAction(response([r(1, "sent")]))).toBe("success");
  });
  it("nada enviado -> failure", () => {
    expect(resolveBulkUiAction(response([r(1, "failed")]))).toBe("failure");
  });
  it("INCERTO vence o sucesso: há envio por confirmar, então não conclui", () => {
    expect(
      resolveBulkUiAction(response([r(1, "sent"), r(2, "uncertain")])),
    ).toBe("uncertain");
  });
  it("só incerto -> uncertain (não é failure)", () => {
    expect(resolveBulkUiAction(response([r(1, "uncertain")]))).toBe(
      "uncertain",
    );
  });
  it("sucesso parcial com falha confirmada (sem incerto) continua success, como antes", () => {
    expect(resolveBulkUiAction(response([r(1, "sent"), r(2, "failed")]))).toBe(
      "success",
    );
  });
  it("reautorização tem prioridade", () => {
    expect(
      resolveBulkUiAction({
        ...response([r(1, "uncertain")]),
        authorizationUrl: "https://a.example",
      }),
    ).toBe("authorization");
  });
  it("lote vazio / não tentado -> failure", () => {
    expect(resolveBulkUiAction(response([r(1, "notAttempted")]))).toBe(
      "failure",
    );
  });
});
