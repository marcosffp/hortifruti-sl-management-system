/**
 * Política de segurança do navegador (CSP e headers). Fica fora de `proxy.ts` e `next.config.ts`
 * para ser testável sem subir o servidor.
 *
 * Origens liberadas, e por quê:
 * - `img-src https://*.tile.openstreetmap.org`: tiles do mapa de rota (`Map.tsx`, Leaflet).
 * - `connect-src https://viacep.com.br`: consulta de CEP feita direto do navegador (`cepService`).
 * - `connect-src <API>` e `<WS>`: só quando absolutos (o `/api` same-origin já está em 'self').
 * - `style-src-attr` só aceita os hashes dos 2 `style=""` do next/image; ver `buildCsp`.
 * - Fontes (Geist, Geist Mono e Poppins) vêm do `next/font`, baixadas no build e servidas de
 *   'self': `style-src-elem` e `font-src` não liberam mais nenhuma origem do Google.
 * Google Places e OSRM são chamados pelo SERVIDOR (Server Actions), portanto não entram na CSP do
 * navegador. O CDN do jsdelivr (bootstrap-icons, sem nenhum uso) foi removido da política.
 */

/**
 * sha256 (base64) dos únicos `style=""` que o `next/image` emite no HTML do servidor: `<Image>`
 * comum (`color:transparent`) e `<Image fill>` (posicionamento absoluto + `color:transparent`).
 * Se uma atualização do Next mudar esses textos, o e2e de violações (`seguranca.spec.ts`) acusa.
 */
const NEXT_IMAGE_STYLE_HASHES = [
  "'sha256-zlqnbDt84zf1iSefLU/ImC54isoprH/MRiVZGskwexk='", // color:transparent
  "'sha256-ZDrxqUOB4m/L0JWL/+gS52g1CRH0l/qwMhjTw5Z/Fsc='", // fill
].join(" ");

export interface CspOptions {
  nonce: string;
  /** `NEXT_PUBLIC_API_URL`; só entra se for uma URL absoluta. */
  apiUrl?: string;
  /** `NEXT_PUBLIC_WS_URL`. */
  wsUrl?: string;
  /** Em dev o React usa `eval()` para stack traces; nunca em produção. */
  isDev?: boolean;
}

export function buildCsp({
  nonce,
  apiUrl = "",
  wsUrl = "",
  isDev = false,
}: CspOptions): string {
  // Um caminho relativo (ex.: "/api") já está coberto por 'self' e não é origem válida em CSP.
  const apiOrigin = /^https?:\/\//.test(apiUrl) ? apiUrl : "";
  const connectSrc = ["'self'", "https://viacep.com.br", apiOrigin, wsUrl]
    .filter(Boolean)
    .join(" ");

  return [
    `default-src 'self'`,
    `script-src 'self' 'nonce-${nonce}' 'strict-dynamic'${isDev ? " 'unsafe-eval'" : ""}`,
    // Nível 3. `style-src-attr` NÃO tem mais 'unsafe-inline': só os dois atributos exatos que o
    // `next/image` emite em <img>, liberados por hash. Os `style={{...}}` do
    // React são aplicados via CSSOM no cliente, que a CSP não bloqueia; os estilos estáticos que
    // vinham no HTML do servidor viraram classes Tailwind. Se alguém voltar a renderizar um
    // `style=""` literal no servidor, `e2e/seguranca.spec.ts` acusa a violação.
    `style-src-elem 'self'`,
    `style-src-attr 'unsafe-hashes' ${NEXT_IMAGE_STYLE_HASHES}`,
    `img-src 'self' data: blob: https://*.tile.openstreetmap.org`,
    `font-src 'self'`,
    // Web Workers do OCR do Cartão CNPJ (public/ocr), servidos pelo próprio app.
    `worker-src 'self'`,
    `connect-src ${connectSrc}`,
    `frame-src 'self' blob:`,
    `object-src 'none'`,
    `frame-ancestors 'none'`,
    `base-uri 'self'`,
    `form-action 'self'`,
  ].join("; ");
}

/** Headers estáticos aplicados a todas as rotas (`next.config.ts`). */
export const staticSecurityHeaders = [
  {
    key: "Strict-Transport-Security",
    value: "max-age=63072000; includeSubDomains; preload",
  },
  { key: "X-Content-Type-Options", value: "nosniff" },
  { key: "X-Frame-Options", value: "DENY" },
  { key: "Referrer-Policy", value: "strict-origin-when-cross-origin" },
  // `camera=(self)`: a captura de nota usa <input capture> e o pareamento de dispositivo.
  {
    key: "Permissions-Policy",
    value:
      "camera=(self), microphone=(), geolocation=(), payment=(), usb=(), interest-cohort=()",
  },
];
