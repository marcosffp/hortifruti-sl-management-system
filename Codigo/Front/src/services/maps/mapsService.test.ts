import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { jsonResponse, stubFetch } from "@/test/http";
import {
  getPlaceDetails,
  getPlacesAutocomplete,
  getRoute,
} from "./mapsService";

/**
 * P-01: autocomplete, detalhes e rota passam pelo BACKEND (`/api/maps/*`). Nada aqui fala com o
 * Google ou com o OSRM, e o navegador não tem nenhuma chave.
 */

const origin = { lat: 0.1, lng: 0.2 };
const destination = { lat: 0.3, lng: 0.4 };
let logged: string[];

beforeEach(() => {
  logged = [];
  vi.spyOn(console, "error").mockImplementation((...a) => {
    logged.push(a.join(" "));
  });
  vi.stubGlobal("location", { href: "http://localhost/x", pathname: "/x" });
});
afterEach(() => vi.unstubAllGlobals());

const lastCall = (mock: ReturnType<typeof vi.fn>) => ({
  url: String(mock.mock.calls.at(-1)?.[0]),
  init: (mock.mock.calls.at(-1)?.[1] ?? {}) as RequestInit,
});

describe("getPlacesAutocomplete", () => {
  it("chama GET /api/maps/places/autocomplete com a sessão (cookie), sem chave nem corpo", async () => {
    const fetchMock = stubFetch(async () =>
      jsonResponse([{ description: "Rua A", place_id: "p1", extra: "x" }]),
    );

    const result = await getPlacesAutocomplete("Rua A");

    expect(result).toEqual([
      { description: "Rua A", place_id: "p1", extra: "x" },
    ]);
    const { url, init } = lastCall(fetchMock);
    expect(url).toBe("/api/maps/places/autocomplete?input=Rua%20A");
    expect(init.credentials).toBe("include");
    expect(init.method ?? "GET").toBe("GET");
    expect(init.body).toBeUndefined();
    expect(url).not.toMatch(/key=/i);
  });

  it("entrada curta ou que não é texto: [] e nenhuma chamada", async () => {
    const fetchMock = stubFetch(async () => jsonResponse([]));
    expect(await getPlacesAutocomplete("ab")).toEqual([]);
    expect(await getPlacesAutocomplete("   a  ")).toEqual([]);
    expect(await getPlacesAutocomplete(undefined as unknown as string)).toEqual(
      [],
    );
    expect(fetchMock).not.toHaveBeenCalled();
  });

  it("codifica a entrada (não deixa criar outros parâmetros) e limita a 200 caracteres", async () => {
    const fetchMock = stubFetch(async () => jsonResponse([]));
    await getPlacesAutocomplete(`Rua &key=outra ${"x".repeat(500)}`);
    const { url } = lastCall(fetchMock);
    const params = new URL(url, "http://localhost").searchParams;
    expect([...params.keys()]).toEqual(["input"]);
    expect((params.get("input") ?? "").length).toBeLessThanOrEqual(200);
    expect(url).toContain("%26key%3Doutra");
  });

  it.each([
    401, 403, 429, 502, 500,
  ])("HTTP %i: [] (a tela segue sem sugestões) e o erro é registrado sem dados sensíveis", async (status) => {
    // 401 também tenta o refresh; ele é recusado e o resultado continua sendo [].
    stubFetch(async () => jsonResponse({ message: "falhou" }, status));
    expect(await getPlacesAutocomplete("Rua A")).toEqual([]);
    expect(logged.length).toBeGreaterThan(0);
    expect(logged.join(" ")).not.toMatch(/eyJ|key=|senha=/i);
  });

  it("resposta fora do formato: [] e itens malformados descartados", async () => {
    stubFetch(async () => jsonResponse({ nao: "e lista" }));
    expect(await getPlacesAutocomplete("Rua A")).toEqual([]);

    stubFetch(async () =>
      jsonResponse([
        { description: "ok", place_id: "p" },
        { description: 1 },
        null,
        { place_id: "x" },
      ]),
    );
    expect(await getPlacesAutocomplete("Rua A")).toEqual([
      { description: "ok", place_id: "p" },
    ]);
  });

  it("cancelamento é relançado (AbortError), não vira lista vazia nem é registrado como erro", async () => {
    const controller = new AbortController();
    stubFetch(
      (_url, init) =>
        new Promise((_resolve, reject) => {
          (init?.signal as AbortSignal).addEventListener("abort", () =>
            reject((init?.signal as AbortSignal).reason),
          );
        }),
    );
    const pending = getPlacesAutocomplete("Rua A", controller.signal);
    controller.abort();
    await expect(pending).rejects.toMatchObject({ name: "AbortError" });
    expect(logged).toEqual([]);
  });
});

describe("getPlaceDetails", () => {
  it.each([
    "x&fields=formatted_phone_number",
    "abc?key=outra",
    "a b",
    "",
    "a".repeat(301),
    "../etc",
  ])("place_id inválido %j: null sem chamada", async (placeId) => {
    const fetchMock = stubFetch(async () => jsonResponse({}));
    expect(await getPlaceDetails(placeId)).toBeNull();
    expect(fetchMock).not.toHaveBeenCalled();
  });

  it("válido: GET com placeId codificado e devolve os detalhes", async () => {
    const body = {
      address: "Rua A, 10",
      place_id: "ChIJ_a-1",
      coordenadas: { lat: 0, lng: 0 },
    };
    const fetchMock = stubFetch(async () => jsonResponse(body));
    expect(await getPlaceDetails("ChIJ_a-1")).toEqual(body);
    expect(lastCall(fetchMock).url).toBe(
      "/api/maps/places/details?placeId=ChIJ_a-1",
    );
  });

  it.each([
    404, 429, 502,
  ])("HTTP %i ou corpo sem endereço: null", async (status) => {
    stubFetch(async () => jsonResponse({ message: "x" }, status));
    expect(await getPlaceDetails("ChIJabc")).toBeNull();
  });

  it("corpo sem `address`: null", async () => {
    stubFetch(async () => jsonResponse({ place_id: "x" }));
    expect(await getPlaceDetails("ChIJabc")).toBeNull();
  });
});

describe("getRoute", () => {
  it("POST /api/maps/route com SÓ origem e destino (nenhum outro dado) e converte a resposta", async () => {
    const fetchMock = stubFetch(async () =>
      jsonResponse([
        { lat: 0.1, lng: 0.2 },
        { lat: 0.3, lng: 0.4 },
        { lat: "x" },
        null,
      ]),
    );
    const points = await getRoute(
      { ...origin, nome: "Cliente Fictício" } as typeof origin,
      destination,
    );
    expect(points).toEqual([
      { lat: 0.1, lng: 0.2 },
      { lat: 0.3, lng: 0.4 },
    ]);
    const { url, init } = lastCall(fetchMock);
    expect(url).toBe("/api/maps/route");
    expect(init.method).toBe("POST");
    expect(JSON.parse(String(init.body))).toEqual({ origin, destination });
  });

  it.each([
    [{ lat: 91, lng: 0 }, destination],
    [{ lat: 0, lng: 181 }, destination],
    [origin, { lat: Number.NaN, lng: 0 }],
    [origin, { lat: "1;2" as unknown as number, lng: 0 }],
    [undefined as unknown as typeof origin, destination],
  ])("coordenadas inválidas %#: [] sem chamada", async (o, d) => {
    const fetchMock = stubFetch(async () => jsonResponse([]));
    expect(await getRoute(o, d)).toEqual([]);
    expect(fetchMock).not.toHaveBeenCalled();
  });

  it.each([
    429, 502,
  ])("HTTP %i: [] (o mapa fica sem a linha, o frete não é afetado)", async (status) => {
    stubFetch(async () => jsonResponse({ message: "x" }, status));
    expect(await getRoute(origin, destination)).toEqual([]);
  });

  it("falha de rede numa escrita (POST): UMA tentativa só, [] ao final", async () => {
    const fetchMock = stubFetch(async () => {
      throw new TypeError("Failed to fetch");
    });
    expect(await getRoute(origin, destination)).toEqual([]);
    expect(fetchMock).toHaveBeenCalledTimes(1);
  });
});
