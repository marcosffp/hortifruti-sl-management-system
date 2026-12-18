/**
 * Utilitários de data. Três tipos de valor são tratados de forma distinta (não são equivalentes):
 *
 * 1. DATA CIVIL (`YYYY-MM-DD`, `LocalDate` no backend): data de venda, vencimento, período de
 *    filtro. Não tem horário nem fuso. NUNCA passa por `new Date("YYYY-MM-DD")` (interpretado em
 *    UTC, mostra o dia anterior em UTC-3) nem por `toISOString()` (serializa em UTC, vira o dia
 *    seguinte depois das 21h em Brasília). Toda a aritmética civil aqui usa `Date.UTC` apenas como
 *    calendário, então o resultado independe do fuso do dispositivo.
 * 2. HORA DE PAREDE (`YYYY-MM-DDTHH:mm:ss`, `LocalDateTime` no backend, sem fuso no JSON): o
 *    backend serializa em `America/Sao_Paulo` (`spring.jackson.time-zone`). É exibida como veio,
 *    sem conversão; só vira instante quando é preciso comparar com o relógio (`parseWallClockSaoPaulo`).
 * 3. INSTANTE (ISO com `Z`/offset): um ponto real no tempo; exibido sempre em `America/Sao_Paulo`.
 *
 * "Hoje" é sempre o dia de Brasília, não o do dispositivo.
 */

const SAO_PAULO_TZ = "America/Sao_Paulo";
const PLACEHOLDER = "—";

const CIVIL_DATE_RE = /^(\d{4})-(\d{2})-(\d{2})$/;
const WALL_CLOCK_RE =
  /^(\d{4})-(\d{2})-(\d{2})[T ](\d{2}):(\d{2})(?::(\d{2})(?:\.\d+)?)?$/;

export interface DateInterval {
  start: string;
  end: string;
}

// ---------------------------------------------------------------------------------------------
// Data civil
// ---------------------------------------------------------------------------------------------

function pad(value: number, size = 2): string {
  return String(value).padStart(size, "0");
}

function civilToString(year: number, month: number, day: number): string {
  return `${pad(year, 4)}-${pad(month)}-${pad(day)}`;
}

/** Normaliza (ano, mês 1-12, dia, podendo extrapolar) para uma data civil, via calendário UTC. */
function normalizeCivil(year: number, month: number, day: number): string {
  // `Date.UTC` trata anos 0-99 como 1900-1999; `setUTCFullYear` evita isso.
  const base = new Date(0);
  base.setUTCFullYear(year, month - 1, day);
  base.setUTCHours(0, 0, 0, 0);
  return civilToString(
    base.getUTCFullYear(),
    base.getUTCMonth() + 1,
    base.getUTCDate(),
  );
}

/** Extrai `[ano, mês, dia]` de uma data civil estrita (`YYYY-MM-DD`) válida; senão `null`. */
export function parseCivilDateParts(
  value: unknown,
): [number, number, number] | null {
  if (typeof value !== "string") return null;
  const match = CIVIL_DATE_RE.exec(value);
  if (!match) return null;
  const year = Number(match[1]);
  const month = Number(match[2]);
  const day = Number(match[3]);
  if (month < 1 || month > 12 || day < 1) return null;
  const probe = new Date(0);
  probe.setUTCFullYear(year, month - 1, day);
  // Rejeita datas que "rolam" (2026-02-30 viraria 02/03).
  if (
    probe.getUTCFullYear() !== year ||
    probe.getUTCMonth() !== month - 1 ||
    probe.getUTCDate() !== day
  ) {
    return null;
  }
  return [year, month, day];
}

export function isValidCivilDate(value: unknown): value is string {
  return parseCivilDateParts(value) !== null;
}

/**
 * Aceita `YYYY-MM-DD` ou um valor que comece com ela (`YYYY-MM-DDTHH:mm...`, caso o backend mande
 * `LocalDate` com sufixo) e devolve só a parte civil, ou `null` se inválida/ausente.
 */
export function toCivilDate(value: string | null | undefined): string | null {
  if (typeof value !== "string" || value.length < 10) return null;
  const head = value.slice(0, 10);
  if (value.length > 10 && value[10] !== "T" && value[10] !== " ") return null;
  return isValidCivilDate(head) ? head : null;
}

/** `YYYY-MM-DD` -> `Date` à meia-noite LOCAL do dia (para APIs que exigem `Date`); inválida -> `null`. */
export function parseLocalDate(value: string | null | undefined): Date | null {
  const civil = toCivilDate(value);
  if (!civil) return null;
  const parts = parseCivilDateParts(civil);
  if (!parts) return null;
  const date = new Date(0);
  date.setFullYear(parts[0], parts[1] - 1, parts[2]);
  date.setHours(0, 0, 0, 0);
  return date;
}

/** `Date` -> `YYYY-MM-DD` pelos componentes LOCAIS (o inverso de `parseLocalDate`). */
export function formatLocalISODate(date: Date): string {
  if (Number.isNaN(date.getTime())) {
    throw new RangeError("Data inválida");
  }
  return civilToString(date.getFullYear(), date.getMonth() + 1, date.getDate());
}

export function addDaysToCivilDate(civil: string, days: number): string {
  const parts = parseCivilDateParts(civil);
  if (!parts) throw new RangeError(`Data civil inválida: ${civil}`);
  return normalizeCivil(parts[0], parts[1], parts[2] + days);
}

/** Dia da semana de uma data civil: 0 = domingo ... 6 = sábado. */
export function civilDayOfWeek(civil: string): number {
  const parts = parseCivilDateParts(civil);
  if (!parts) throw new RangeError(`Data civil inválida: ${civil}`);
  const d = new Date(0);
  d.setUTCFullYear(parts[0], parts[1] - 1, parts[2]);
  return d.getUTCDay();
}

export function firstDayOfMonth(civil: string): string {
  const parts = parseCivilDateParts(civil);
  if (!parts) throw new RangeError(`Data civil inválida: ${civil}`);
  return civilToString(parts[0], parts[1], 1);
}

export function lastDayOfMonth(civil: string): string {
  const parts = parseCivilDateParts(civil);
  if (!parts) throw new RangeError(`Data civil inválida: ${civil}`);
  return normalizeCivil(parts[0], parts[1] + 1, 0);
}

/** Compara datas civis (-1, 0, 1). Datas `YYYY-MM-DD` ordenam lexicograficamente. */
export function compareCivilDates(a: string, b: string): number {
  if (!isValidCivilDate(a) || !isValidCivilDate(b)) {
    throw new RangeError(`Data civil inválida: ${a} / ${b}`);
  }
  if (a === b) return 0;
  return a < b ? -1 : 1;
}

/** `true` se `start <= end` (período inclusivo nos dois extremos). `false` se alguma for inválida. */
export function isCivilRangeOrdered(start: string, end: string): boolean {
  return isValidCivilDate(start) && isValidCivilDate(end) && start <= end;
}

/** Quantidade de dias de `from` até `to` (negativo se `to` for anterior). */
export function civilDaysBetween(from: string, to: string): number {
  const f = parseCivilDateParts(from);
  const t = parseCivilDateParts(to);
  if (!f || !t) throw new RangeError(`Data civil inválida: ${from} / ${to}`);
  const a = new Date(0);
  a.setUTCFullYear(f[0], f[1] - 1, f[2]);
  const b = new Date(0);
  b.setUTCFullYear(t[0], t[1] - 1, t[2]);
  return Math.round((b.getTime() - a.getTime()) / 86_400_000);
}

/**
 * Formata uma data civil com `Intl`, ancorada em UTC ao meio-dia: nenhum fuso do dispositivo
 * consegue deslocar o dia. Inválida/ausente -> `—`.
 */
export function formatCivilDate(
  value: string | null | undefined,
  options: Intl.DateTimeFormatOptions = {
    day: "2-digit",
    month: "2-digit",
    year: "numeric",
  },
): string {
  const civil = toCivilDate(value);
  const parts = civil ? parseCivilDateParts(civil) : null;
  if (!parts) return PLACEHOLDER;
  const anchor = new Date(0);
  anchor.setUTCFullYear(parts[0], parts[1] - 1, parts[2]);
  anchor.setUTCHours(12, 0, 0, 0);
  return new Intl.DateTimeFormat("pt-BR", {
    ...options,
    timeZone: "UTC",
  }).format(anchor);
}

/** `2026-12-17` -> `17/12/2026`. */
export function formatCivilDateBR(value: string | null | undefined): string {
  return formatCivilDate(value);
}

// ---------------------------------------------------------------------------------------------
// "Hoje" e intervalos (sempre no calendário de Brasília)
// ---------------------------------------------------------------------------------------------

// Formata um instante no fuso de Brasília como YYYY-MM-DD, independente do fuso do dispositivo.
export function toSaoPauloDateString(date: Date = new Date()): string {
  return new Intl.DateTimeFormat("en-CA", {
    timeZone: SAO_PAULO_TZ,
    year: "numeric",
    month: "2-digit",
    day: "2-digit",
  }).format(date);
}

export function todaySaoPaulo(now: Date = new Date()): string {
  return toSaoPauloDateString(now);
}

/** Primeiro e último dia do mês de Brasília que contém `now`. */
export function getCurrentMonthInterval(now: Date = new Date()): DateInterval {
  const today = todaySaoPaulo(now);
  return { start: firstDayOfMonth(today), end: lastDayOfMonth(today) };
}

/**
 * Mês corrente, mas com o fim limitado a hoje. A API de extratos do BB rejeita datas futuras,
 * então o fim do "mês atual" nunca passa de hoje.
 */
export function getCurrentMonthIntervalUntilToday(
  now: Date = new Date(),
): DateInterval {
  const today = todaySaoPaulo(now);
  const lastDay = lastDayOfMonth(today);
  return {
    start: firstDayOfMonth(today),
    end: lastDay < today ? lastDay : today,
  };
}

/** Primeiro e último dia do mês ANTERIOR ao de hoje (em Brasília). */
export function getLastMonthInterval(now: Date = new Date()): DateInterval {
  const today = todaySaoPaulo(now);
  const lastOfPrevious = addDaysToCivilDate(firstDayOfMonth(today), -1);
  return { start: firstDayOfMonth(lastOfPrevious), end: lastOfPrevious };
}

/**
 * Semana passada, de segunda a SÁBADO (inclusivo). A semana "passada" é a que começa na segunda
 * anterior à segunda desta semana; no domingo ainda se considera a semana que termina nele.
 *
 * Histórico (FRONT-007): a versão anterior calculava "segunda + 6" (que é domingo, apesar do nome
 * `lastSaturday`) à 23:59:59.999 LOCAL e serializava com `toISOString()` (UTC). Em Brasília isso já
 * é a madrugada do dia seguinte em UTC, e o fim saía na SEGUNDA-feira; em UTC saía no domingo.
 * Segunda a sábado segue a intenção registrada no código (`lastSaturday`) e a especificação da
 * Etapa 3; se o negócio quiser até domingo, basta trocar `WEEK_LAST_DAY_OFFSET` para 6.
 */
const WEEK_LAST_DAY_OFFSET = 5; // segunda (0) + 5 = sábado

export function getWeekInterval(now: Date = new Date()): DateInterval {
  const today = todaySaoPaulo(now);
  const daysSinceMonday = (civilDayOfWeek(today) + 6) % 7;
  const lastMonday = addDaysToCivilDate(today, -daysSinceMonday - 7);
  return {
    start: lastMonday,
    end: addDaysToCivilDate(lastMonday, WEEK_LAST_DAY_OFFSET),
  };
}

/** Últimos `days` dias, incluindo hoje (ex.: 7 -> de hoje-6 até hoje). */
export function getLastDaysInterval(
  days: number,
  now: Date = new Date(),
): DateInterval {
  const today = todaySaoPaulo(now);
  return { start: addDaysToCivilDate(today, -(days - 1)), end: today };
}

/** Mês (1-12) e ano de Brasília para `now`. */
export function currentMonthYearSaoPaulo(now: Date = new Date()): {
  month: number;
  year: number;
} {
  const parts = parseCivilDateParts(todaySaoPaulo(now));
  if (!parts) throw new RangeError("Data atual inválida");
  return { month: parts[1], year: parts[0] };
}

// ---------------------------------------------------------------------------------------------
// Hora de parede de Brasília (LocalDateTime sem fuso)
// ---------------------------------------------------------------------------------------------

/** `2026-12-17T10:05:00` -> `17/12/2026, 10:05:00`, sem conversão de fuso. Inválida -> `—`. */
export function formatWallClockBR(value: string | null | undefined): string {
  if (typeof value !== "string") return PLACEHOLDER;
  const match = WALL_CLOCK_RE.exec(value.trim());
  if (!match || !isValidCivilDate(`${match[1]}-${match[2]}-${match[3]}`)) {
    return PLACEHOLDER;
  }
  const [, y, mo, d, h, mi, s] = match;
  return `${d}/${mo}/${y}, ${h}:${mi}:${s ?? "00"}`;
}

/** Só a data (`dd/MM/yyyy`) de uma hora de parede. */
export function formatWallClockDateBR(
  value: string | null | undefined,
): string {
  return typeof value === "string"
    ? formatCivilDateBR(value.slice(0, 10))
    : PLACEHOLDER;
}

/** Só a hora (`HH:mm`) de uma hora de parede. */
export function formatWallClockTimeBR(
  value: string | null | undefined,
  withSeconds = false,
): string {
  const full = formatWallClockBR(value);
  if (full === PLACEHOLDER) return PLACEHOLDER;
  const time = full.slice(12);
  return withSeconds ? time : time.slice(0, 5);
}

function saoPauloOffsetMinutes(at: Date): number {
  const parts = new Intl.DateTimeFormat("en-US", {
    timeZone: SAO_PAULO_TZ,
    hourCycle: "h23",
    year: "numeric",
    month: "2-digit",
    day: "2-digit",
    hour: "2-digit",
    minute: "2-digit",
    second: "2-digit",
  }).formatToParts(at);
  const get = (type: string) =>
    Number(parts.find((p) => p.type === type)?.value);
  const asUtc = Date.UTC(
    get("year"),
    get("month") - 1,
    get("day"),
    get("hour"),
    get("minute"),
    get("second"),
  );
  return Math.round((asUtc - Math.floor(at.getTime() / 1000) * 1000) / 60000);
}

/**
 * Converte uma hora de parede de Brasília no instante real. Necessário para comparar com
 * `Date.now()` (ex.: contagem regressiva), já que o dispositivo pode estar em outro fuso.
 */
export function parseWallClockSaoPaulo(
  value: string | null | undefined,
): Date | null {
  if (typeof value !== "string") return null;
  const match = WALL_CLOCK_RE.exec(value.trim());
  if (!match || !isValidCivilDate(`${match[1]}-${match[2]}-${match[3]}`)) {
    return null;
  }
  const [, y, mo, d, h, mi, s] = match;
  const asIfUtc = new Date(0);
  asIfUtc.setUTCFullYear(Number(y), Number(mo) - 1, Number(d));
  asIfUtc.setUTCHours(Number(h), Number(mi), Number(s ?? 0), 0);
  const offset = saoPauloOffsetMinutes(asIfUtc);
  return new Date(asIfUtc.getTime() - offset * 60000);
}

// ---------------------------------------------------------------------------------------------
// Instante real (ISO com fuso)
// ---------------------------------------------------------------------------------------------

/** `true` se o texto traz fuso explícito (`Z` ou `±HH:MM`), ou seja, é um instante real. */
export function hasExplicitOffset(value: string): boolean {
  return /(?:[zZ]|[+-]\d{2}:?\d{2})$/.test(value.trim());
}

/**
 * Data (`dd/MM/yyyy`) de um texto cuja natureza varia (ex.: `date` da NF-e vem do provedor fiscal):
 * com fuso explícito é um instante e vira o dia de Brasília; sem fuso é data civil/hora de parede.
 */
export function formatDateAutoBR(value: string | null | undefined): string {
  if (typeof value !== "string" || !value) return PLACEHOLDER;
  if (value.length > 10 && hasExplicitOffset(value)) {
    return formatInstantBR(value, {
      day: "2-digit",
      month: "2-digit",
      year: "numeric",
    });
  }
  return formatWallClockDateBR(value);
}

/** Formata um instante em `America/Sao_Paulo`. Inválido/ausente -> `—`. */
export function formatInstantBR(
  value: string | number | Date | null | undefined,
  options: Intl.DateTimeFormatOptions = {
    day: "2-digit",
    month: "2-digit",
    year: "numeric",
    hour: "2-digit",
    minute: "2-digit",
    second: "2-digit",
  },
): string {
  if (value === null || value === undefined || value === "") return PLACEHOLDER;
  const date = value instanceof Date ? value : new Date(value);
  if (Number.isNaN(date.getTime())) return PLACEHOLDER;
  return new Intl.DateTimeFormat("pt-BR", {
    ...options,
    timeZone: SAO_PAULO_TZ,
  }).format(date);
}
