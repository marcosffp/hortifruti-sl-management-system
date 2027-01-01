import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import {
  addDaysToCivilDate,
  civilDayOfWeek,
  civilDaysBetween,
  compareCivilDates,
  currentMonthYearSaoPaulo,
  firstDayOfMonth,
  formatCivilDate,
  formatCivilDateBR,
  formatDateAutoBR,
  formatInstantBR,
  formatLocalISODate,
  formatWallClockBR,
  formatWallClockDateBR,
  formatWallClockTimeBR,
  getCurrentMonthInterval,
  getCurrentMonthIntervalUntilToday,
  getLastDaysInterval,
  getLastMonthInterval,
  getWeekInterval,
  isCivilRangeOrdered,
  isValidCivilDate,
  lastDayOfMonth,
  parseCivilDateParts,
  parseLocalDate,
  parseWallClockSaoPaulo,
  toCivilDate,
  todaySaoPaulo,
  toSaoPauloDateString,
} from "./dateUtils";

describe("toSaoPauloDateString", () => {
  it("usa o dia de Brasília, não o dia UTC", () => {
    // 02:30Z de 18/12 ainda é 23:30 de 17/12 em Brasília (UTC-3).
    expect(toSaoPauloDateString(new Date("2026-12-18T02:30:00Z"))).toBe(
      "2026-12-17",
    );
  });

  it("vira o dia às 00:00 de Brasília", () => {
    expect(toSaoPauloDateString(new Date("2026-12-18T03:00:00Z"))).toBe(
      "2026-12-18",
    );
  });

  it("formata com zeros à esquerda no padrão YYYY-MM-DD", () => {
    expect(toSaoPauloDateString(new Date("2026-01-05T15:00:00Z"))).toBe(
      "2026-01-05",
    );
  });

  it("não depende do fuso do processo (resultado igual ao de qualquer máquina)", () => {
    const original = process.env.TZ;
    try {
      process.env.TZ = "Asia/Tokyo";
      expect(toSaoPauloDateString(new Date("2026-12-18T02:30:00Z"))).toBe(
        "2026-12-17",
      );
    } finally {
      process.env.TZ = original;
    }
  });

  it("usa a data atual quando chamada sem argumento", () => {
    vi.useFakeTimers();
    vi.setSystemTime(new Date("2026-06-30T12:00:00Z"));
    expect(toSaoPauloDateString()).toBe("2026-06-30");
  });
});

describe("todaySaoPaulo", () => {
  it("devolve a data de hoje em Brasília", () => {
    vi.useFakeTimers();
    vi.setSystemTime(new Date("2026-12-18T01:00:00Z"));
    expect(todaySaoPaulo()).toBe("2026-12-17");
  });
});

// Os intervalos são calculados no calendário de Brasília (não no fuso do dispositivo) e a suíte
// roda tanto em America/Sao_Paulo (padrão) quanto em UTC (`TEST_TZ=UTC`): o resultado tem de ser
// idêntico nos dois. O fuso do processo é fixado em src/test/globalSetup.ts.
const TEST_TZ = process.env.TEST_TZ || "America/Sao_Paulo";

describe("intervalos (calendário de Brasília)", () => {
  beforeEach(() => {
    vi.useFakeTimers();
  });

  afterEach(() => {
    vi.useRealTimers();
  });

  it("o processo de teste roda no fuso configurado (TEST_TZ)", () => {
    // Offsets de 17/12/2026 (getTimezoneOffset: minutos a oeste de UTC). Tóquio (leste de UTC) é um
    // fuso extra de verificação: é onde `toISOString()` de uma meia-noite local volta um dia.
    const expected: Record<string, number> = {
      "America/Sao_Paulo": 180,
      UTC: 0,
      "Asia/Tokyo": -540,
    };
    expect(new Date("2026-12-17T12:00:00Z").getTimezoneOffset()).toBe(
      expected[TEST_TZ],
    );
  });

  describe("getLastMonthInterval", () => {
    it("devolve primeiro e último dia do mês anterior", () => {
      vi.setSystemTime(new Date("2026-12-17T15:00:00Z"));
      expect(getLastMonthInterval()).toEqual({
        start: "2026-11-01",
        end: "2026-11-30",
      });
    });

    it("em janeiro, volta para dezembro do ano anterior", () => {
      vi.setSystemTime(new Date("2026-01-10T15:00:00Z"));
      expect(getLastMonthInterval()).toEqual({
        start: "2025-12-01",
        end: "2025-12-31",
      });
    });

    it("considera ano bissexto (fevereiro de 2028 tem 29 dias)", () => {
      vi.setSystemTime(new Date("2028-03-15T15:00:00Z"));
      expect(getLastMonthInterval()).toEqual({
        start: "2028-02-01",
        end: "2028-02-29",
      });
    });

    it("fevereiro de ano não bissexto tem 28 dias", () => {
      vi.setSystemTime(new Date("2027-03-15T15:00:00Z"));
      expect(getLastMonthInterval().end).toBe("2027-02-28");
    });

    it("no 1º dia do mês, ainda às 00:30 de Brasília (03:30Z), olha o mês anterior", () => {
      vi.setSystemTime(new Date("2026-12-01T03:30:00Z"));
      expect(getLastMonthInterval()).toEqual({
        start: "2026-11-01",
        end: "2026-11-30",
      });
    });

    it("na noite do último dia do mês em Brasília (já é dia 1º em UTC), ainda é o mês corrente", () => {
      // 23:30 de 30/11 em Brasília = 02:30Z de 01/12. O mês de Brasília é novembro.
      vi.setSystemTime(new Date("2026-12-01T02:30:00Z"));
      expect(getLastMonthInterval()).toEqual({
        start: "2026-10-01",
        end: "2026-10-31",
      });
    });
  });

  describe("getCurrentMonthInterval", () => {
    it("primeiro e último dia do mês de Brasília", () => {
      vi.setSystemTime(new Date("2026-12-17T15:00:00Z"));
      expect(getCurrentMonthInterval()).toEqual({
        start: "2026-12-01",
        end: "2026-12-31",
      });
    });

    it("não vira para o mês seguinte às 21h de Brasília no último dia (regressão de um dia)", () => {
      // 23:30 de 31/12 em Brasília = 02:30Z de 01/01. O fim do mês corrente é 31/12, não 31/01.
      vi.setSystemTime(new Date("2027-01-01T02:30:00Z"));
      expect(getCurrentMonthInterval()).toEqual({
        start: "2026-12-01",
        end: "2026-12-31",
      });
    });

    it("fevereiro bissexto", () => {
      vi.setSystemTime(new Date("2028-02-10T15:00:00Z"));
      expect(getCurrentMonthInterval()).toEqual({
        start: "2028-02-01",
        end: "2028-02-29",
      });
    });
  });

  describe("getCurrentMonthIntervalUntilToday", () => {
    it("limita o fim a hoje (a API de extratos rejeita datas futuras)", () => {
      vi.setSystemTime(new Date("2026-12-17T15:00:00Z"));
      expect(getCurrentMonthIntervalUntilToday()).toEqual({
        start: "2026-12-01",
        end: "2026-12-17",
      });
    });

    it("no último dia do mês, o fim é o próprio último dia", () => {
      vi.setSystemTime(new Date("2026-12-31T15:00:00Z"));
      expect(getCurrentMonthIntervalUntilToday().end).toBe("2026-12-31");
    });

    it("usa o dia de Brasília: 23:30 de 17/12 (02:30Z de 18/12) ainda é 17/12", () => {
      vi.setSystemTime(new Date("2026-12-18T02:30:00Z"));
      expect(getCurrentMonthIntervalUntilToday().end).toBe("2026-12-17");
    });
  });

  describe("getWeekInterval (semana passada, segunda a sábado)", () => {
    const monday = (iso: string) => civilDayOfWeek(iso) === 1;
    const saturday = (iso: string) => civilDayOfWeek(iso) === 6;

    // Testes originais da Etapa 0, mantidos como estavam (o início sempre esteve correto).
    it("começa na segunda-feira da semana passada", () => {
      // 17/12/2026 é quinta-feira; a segunda da semana passada é 07/12.
      vi.setSystemTime(new Date("2026-12-17T15:00:00Z"));
      expect(getWeekInterval().start).toBe("2026-12-07");
    });

    it("a semana passada é a mesma de segunda a domingo", () => {
      vi.setSystemTime(new Date("2026-12-14T15:00:00Z")); // segunda
      expect(getWeekInterval().start).toBe("2026-12-07");
      vi.setSystemTime(new Date("2026-12-20T15:00:00Z")); // domingo
      expect(getWeekInterval().start).toBe("2026-12-07");
    });

    it("começa na segunda e termina no SÁBADO da semana passada", () => {
      // 17/12/2026 é quinta-feira: a semana passada é 07/12 (seg) a 12/12 (sáb).
      vi.setSystemTime(new Date("2026-12-17T15:00:00Z"));
      const week = getWeekInterval();
      expect(week).toEqual({ start: "2026-12-07", end: "2026-12-12" });
      expect(monday(week.start)).toBe(true);
      expect(saturday(week.end)).toBe(true);
    });

    it("não devolve domingo nem segunda como fim (defeito original do FRONT-007)", () => {
      vi.setSystemTime(new Date("2026-12-17T15:00:00Z"));
      const { end } = getWeekInterval();
      expect(civilDayOfWeek(end)).not.toBe(0);
      expect(civilDayOfWeek(end)).not.toBe(1);
      expect(end).not.toBe("2026-12-13"); // domingo
      expect(end).not.toBe("2026-12-14"); // segunda (valor que o código antigo devolvia em Brasília)
    });

    it.each([
      ["segunda", "2026-12-14T15:00:00Z"],
      ["terça", "2026-12-15T15:00:00Z"],
      ["quarta", "2026-12-16T15:00:00Z"],
      ["quinta", "2026-12-17T15:00:00Z"],
      ["sexta", "2026-12-18T15:00:00Z"],
      ["sábado", "2026-12-19T15:00:00Z"],
      ["domingo", "2026-12-20T15:00:00Z"],
    ])("em qualquer dia da semana (%s) o resultado é a mesma semana", (_dia, instante) => {
      vi.setSystemTime(new Date(instante));
      expect(getWeekInterval()).toEqual({
        start: "2026-12-07",
        end: "2026-12-12",
      });
    });

    it("no domingo à noite em Brasília (já segunda em UTC) ainda é domingo", () => {
      // 23:30 de domingo 20/12 em Brasília = 02:30Z de segunda 21/12.
      vi.setSystemTime(new Date("2026-12-21T02:30:00Z"));
      expect(getWeekInterval()).toEqual({
        start: "2026-12-07",
        end: "2026-12-12",
      });
    });

    it("atravessa a virada de ano", () => {
      // 05/01/2027 é terça: a semana passada é 28/12/2026 (seg) a 02/01/2027 (sáb).
      vi.setSystemTime(new Date("2027-01-05T15:00:00Z"));
      expect(getWeekInterval()).toEqual({
        start: "2026-12-28",
        end: "2027-01-02",
      });
    });

    it("atravessa o fim de mês (fevereiro bissexto -> março)", () => {
      // 02/03/2028 é quinta: a semana passada é 21/02 (seg) a 26/02 (sáb).
      vi.setSystemTime(new Date("2028-03-02T15:00:00Z"));
      expect(getWeekInterval()).toEqual({
        start: "2028-02-21",
        end: "2028-02-26",
      });
      // 08/03/2028 é quarta: 28/02 (seg) a 04/03 (sáb), passando por 29/02.
      vi.setSystemTime(new Date("2028-03-08T15:00:00Z"));
      expect(getWeekInterval()).toEqual({
        start: "2028-02-28",
        end: "2028-03-04",
      });
    });

    it("aceita um instante explícito (sem relógio simulado)", () => {
      expect(getWeekInterval(new Date("2026-12-17T15:00:00Z")).end).toBe(
        "2026-12-12",
      );
    });
  });

  describe("getLastDaysInterval", () => {
    it("os últimos 7 dias incluem hoje", () => {
      vi.setSystemTime(new Date("2026-12-17T15:00:00Z"));
      expect(getLastDaysInterval(7)).toEqual({
        start: "2026-12-11",
        end: "2026-12-17",
      });
    });

    it("atravessa a virada de ano", () => {
      vi.setSystemTime(new Date("2027-01-03T15:00:00Z"));
      expect(getLastDaysInterval(7)).toEqual({
        start: "2026-12-28",
        end: "2027-01-03",
      });
    });
  });

  describe("currentMonthYearSaoPaulo", () => {
    it("mês e ano de Brasília, não de UTC", () => {
      vi.setSystemTime(new Date("2027-01-01T02:30:00Z"));
      expect(currentMonthYearSaoPaulo()).toEqual({ month: 12, year: 2026 });
    });
  });
});

describe("data civil: validação e conversão", () => {
  it("reconhece datas válidas, incluindo 29/02 de ano bissexto", () => {
    expect(isValidCivilDate("2026-12-17")).toBe(true);
    expect(isValidCivilDate("2028-02-29")).toBe(true);
    expect(isValidCivilDate("2000-02-29")).toBe(true);
  });

  it("rejeita datas inexistentes em vez de deixá-las 'rolar' para o mês seguinte", () => {
    expect(isValidCivilDate("2027-02-29")).toBe(false);
    expect(isValidCivilDate("1900-02-29")).toBe(false);
    expect(isValidCivilDate("2026-02-30")).toBe(false);
    expect(isValidCivilDate("2026-04-31")).toBe(false);
    expect(isValidCivilDate("2026-13-01")).toBe(false);
    expect(isValidCivilDate("2026-00-10")).toBe(false);
    expect(isValidCivilDate("2026-12-00")).toBe(false);
  });

  it("rejeita formatos e tipos inválidos", () => {
    for (const bad of [
      "",
      "17/12/2026",
      "2026-1-5",
      "2026-12-17T00:00:00",
      " 2026-12-17",
      "abc",
      null,
      undefined,
      20261217,
    ]) {
      expect(isValidCivilDate(bad)).toBe(false);
    }
    expect(parseCivilDateParts("2026-12-17")).toEqual([2026, 12, 17]);
    expect(parseCivilDateParts("2026-02-30")).toBeNull();
  });

  describe("toCivilDate", () => {
    it("aceita data pura e data seguida de horário", () => {
      expect(toCivilDate("2026-12-17")).toBe("2026-12-17");
      expect(toCivilDate("2026-12-17T10:00:00")).toBe("2026-12-17");
      expect(toCivilDate("2026-12-17 10:00:00")).toBe("2026-12-17");
    });

    it("não desloca a data quando o texto tem fuso (só corta, não converte)", () => {
      expect(toCivilDate("2026-12-17T23:30:00-03:00")).toBe("2026-12-17");
    });

    it("devolve null para ausente ou inválida", () => {
      expect(toCivilDate(null)).toBeNull();
      expect(toCivilDate(undefined)).toBeNull();
      expect(toCivilDate("")).toBeNull();
      expect(toCivilDate("2026-02-30")).toBeNull();
      expect(toCivilDate("2026-12-17xyz")).toBeNull();
    });
  });

  describe("parseLocalDate / formatLocalISODate", () => {
    it("YYYY-MM-DD vira a meia-noite LOCAL do mesmo dia (sem deslocar para o dia anterior)", () => {
      const date = parseLocalDate("2026-12-17");
      expect(date).not.toBeNull();
      expect(date?.getFullYear()).toBe(2026);
      expect(date?.getMonth()).toBe(11);
      expect(date?.getDate()).toBe(17);
      expect(date?.getHours()).toBe(0);
    });

    it("é o inverso de formatLocalISODate (ida e volta preserva o dia)", () => {
      for (const iso of [
        "2026-01-01",
        "2026-12-31",
        "2028-02-29",
        "2026-03-08",
        "2026-11-01",
      ]) {
        const date = parseLocalDate(iso);
        expect(date && formatLocalISODate(date)).toBe(iso);
      }
    });

    it("formatLocalISODate usa o dia local, não o dia UTC", () => {
      // Meia-noite local: em UTC-3 isto é 03:00Z do mesmo dia; toISOString seria o mesmo dia,
      // mas 23:30 local (02:30Z do dia seguinte em SP) é o caso que o toISOString erra.
      const lateEvening = new Date(2026, 11, 17, 23, 30);
      expect(formatLocalISODate(lateEvening)).toBe("2026-12-17");
    });

    it("parseLocalDate devolve null para inválidas", () => {
      expect(parseLocalDate("2026-02-30")).toBeNull();
      expect(parseLocalDate("")).toBeNull();
      expect(parseLocalDate(null)).toBeNull();
      expect(parseLocalDate("nope")).toBeNull();
    });

    it("formatLocalISODate lança para Date inválida (não envia 'NaN-NaN-NaN' à API)", () => {
      expect(() => formatLocalISODate(new Date("x"))).toThrow(RangeError);
    });
  });
});

describe("data civil: aritmética de calendário", () => {
  it("addDaysToCivilDate atravessa mês, ano e fevereiro bissexto", () => {
    expect(addDaysToCivilDate("2026-12-31", 1)).toBe("2027-01-01");
    expect(addDaysToCivilDate("2027-01-01", -1)).toBe("2026-12-31");
    expect(addDaysToCivilDate("2028-02-28", 1)).toBe("2028-02-29");
    expect(addDaysToCivilDate("2028-02-29", 1)).toBe("2028-03-01");
    expect(addDaysToCivilDate("2027-02-28", 1)).toBe("2027-03-01");
    expect(addDaysToCivilDate("2026-12-17", 0)).toBe("2026-12-17");
  });

  it("não é afetada por mudança de horário de verão de outros fusos (somar dias é calendário)", () => {
    // 08/03/2026 é a mudança de horário nos EUA; em Brasília não há horário de verão desde 2019.
    expect(addDaysToCivilDate("2026-03-07", 1)).toBe("2026-03-08");
    expect(addDaysToCivilDate("2026-03-08", 1)).toBe("2026-03-09");
    expect(addDaysToCivilDate("2026-10-31", 1)).toBe("2026-11-01");
    expect(addDaysToCivilDate("2026-11-01", 1)).toBe("2026-11-02");
  });

  it("firstDayOfMonth / lastDayOfMonth", () => {
    expect(firstDayOfMonth("2026-12-17")).toBe("2026-12-01");
    expect(lastDayOfMonth("2026-12-17")).toBe("2026-12-31");
    expect(lastDayOfMonth("2026-01-01")).toBe("2026-01-31");
    expect(lastDayOfMonth("2026-04-10")).toBe("2026-04-30");
    expect(lastDayOfMonth("2028-02-10")).toBe("2028-02-29");
    expect(lastDayOfMonth("2027-02-10")).toBe("2027-02-28");
    expect(lastDayOfMonth("1900-02-10")).toBe("1900-02-28");
    expect(lastDayOfMonth("2000-02-10")).toBe("2000-02-29");
  });

  it("civilDayOfWeek: sábado e domingo", () => {
    expect(civilDayOfWeek("2026-12-12")).toBe(6); // sábado
    expect(civilDayOfWeek("2026-12-13")).toBe(0); // domingo
    expect(civilDayOfWeek("2026-12-14")).toBe(1); // segunda
    expect(civilDayOfWeek("2026-12-17")).toBe(4); // quinta
  });

  it("civilDaysBetween conta dias corridos, com sinal", () => {
    expect(civilDaysBetween("2026-12-17", "2026-12-17")).toBe(0);
    expect(civilDaysBetween("2026-12-17", "2026-12-18")).toBe(1);
    expect(civilDaysBetween("2026-12-17", "2026-12-16")).toBe(-1);
    expect(civilDaysBetween("2026-12-31", "2027-01-01")).toBe(1);
    expect(civilDaysBetween("2028-02-28", "2028-03-01")).toBe(2);
  });

  it("lança erro para data inválida nas operações de calendário", () => {
    expect(() => addDaysToCivilDate("2026-02-30", 1)).toThrow(RangeError);
    expect(() => civilDayOfWeek("x")).toThrow(RangeError);
    expect(() => lastDayOfMonth("")).toThrow(RangeError);
    expect(() => civilDaysBetween("a", "2026-12-17")).toThrow(RangeError);
  });

  describe("comparação e intervalos de filtro", () => {
    it("compareCivilDates ordena por calendário", () => {
      expect(compareCivilDates("2026-12-17", "2026-12-17")).toBe(0);
      expect(compareCivilDates("2026-12-16", "2026-12-17")).toBe(-1);
      expect(compareCivilDates("2027-01-01", "2026-12-31")).toBe(1);
      expect(() => compareCivilDates("2026-02-30", "2026-12-17")).toThrow();
    });

    it("isCivilRangeOrdered é inclusivo nos dois extremos (início == fim vale)", () => {
      expect(isCivilRangeOrdered("2026-12-17", "2026-12-17")).toBe(true);
      expect(isCivilRangeOrdered("2026-12-01", "2026-12-31")).toBe(true);
      expect(isCivilRangeOrdered("2026-12-18", "2026-12-17")).toBe(false);
    });

    it("isCivilRangeOrdered rejeita datas inválidas ou vazias", () => {
      expect(isCivilRangeOrdered("", "2026-12-17")).toBe(false);
      expect(isCivilRangeOrdered("2026-12-01", "2026-02-30")).toBe(false);
    });

    it("compara strings YYYY-MM-DD sem converter para Date (sem deslocamento de um dia)", () => {
      // new Date("2026-12-17") (UTC) > new Date(2026, 11, 17) (local) em fusos negativos seria
      // um falso "maior". Entre datas civis, o resultado deve ser exato.
      expect(compareCivilDates("2026-12-17", "2026-12-17")).toBe(0);
    });
  });
});

describe("data civil: exibição", () => {
  it("formata dd/MM/yyyy sem deslocar o dia (regressão do new Date('YYYY-MM-DD'))", () => {
    expect(formatCivilDateBR("2026-12-17")).toBe("17/12/2026");
    expect(formatCivilDateBR("2026-01-01")).toBe("01/01/2026");
    expect(formatCivilDateBR("2026-12-31")).toBe("31/12/2026");
    expect(formatCivilDateBR("2028-02-29")).toBe("29/02/2028");
  });

  it("aceita data com sufixo de horário e mostra só o dia civil", () => {
    expect(formatCivilDateBR("2026-12-17T00:00:00")).toBe("17/12/2026");
  });

  it("mostra '—' para ausente ou inválida, nunca 'Invalid Date' nem NaN", () => {
    for (const bad of [null, undefined, "", "2026-02-30", "lixo"]) {
      expect(formatCivilDateBR(bad)).toBe("—");
    }
  });

  it("aceita opções de Intl (dia da semana, mês por extenso)", () => {
    expect(formatCivilDate("2026-12-12", { weekday: "long" })).toBe("sábado");
    expect(formatCivilDate("2026-12-13", { weekday: "long" })).toBe("domingo");
    expect(formatCivilDate("2026-12-17", { month: "long" })).toBe("dezembro");
    expect(
      formatCivilDate("2026-12-17", { day: "numeric", month: "long" }),
    ).toBe("17 de dezembro");
  });
});

describe("hora de parede de Brasília (LocalDateTime sem fuso)", () => {
  it("exibe como veio, sem conversão de fuso", () => {
    expect(formatWallClockBR("2026-12-17T10:05:09")).toBe(
      "17/12/2026, 10:05:09",
    );
    expect(formatWallClockBR("2026-12-17T23:59:00")).toBe(
      "17/12/2026, 23:59:00",
    );
    expect(formatWallClockBR("2026-12-17T00:00:00")).toBe(
      "17/12/2026, 00:00:00",
    );
  });

  it("aceita frações de segundo (consultadoEm vem com nanossegundos)", () => {
    expect(formatWallClockBR("2026-12-17T10:05:09.123456789")).toBe(
      "17/12/2026, 10:05:09",
    );
    expect(formatWallClockTimeBR("2026-12-17T10:05:09.123456789")).toBe(
      "10:05",
    );
    expect(formatWallClockTimeBR("2026-12-17T10:05:09.1", true)).toBe(
      "10:05:09",
    );
  });

  it("só a data e só a hora", () => {
    expect(formatWallClockDateBR("2026-12-17T10:05:09")).toBe("17/12/2026");
    expect(formatWallClockTimeBR("2026-12-17T10:05:09")).toBe("10:05");
  });

  it("valores ausentes ou inválidos viram '—'", () => {
    for (const bad of [null, undefined, "", "2026-02-30T10:00:00", "xx"]) {
      expect(formatWallClockBR(bad)).toBe("—");
      expect(formatWallClockTimeBR(bad)).toBe("—");
      expect(formatWallClockDateBR(bad)).toBe("—");
    }
  });

  describe("parseWallClockSaoPaulo (para comparar com o relógio)", () => {
    it("converte a hora de parede de Brasília no instante real, qualquer que seja o fuso do dispositivo", () => {
      expect(parseWallClockSaoPaulo("2026-12-17T10:00:00")?.toISOString()).toBe(
        "2026-12-17T13:00:00.000Z",
      );
      expect(parseWallClockSaoPaulo("2026-12-17T22:00:00")?.toISOString()).toBe(
        "2026-12-18T01:00:00.000Z",
      );
    });

    it("usa o fuso histórico correto (com horário de verão, antes de 2019)", () => {
      // Em janeiro de 2018 Brasília estava em horário de verão (UTC-2).
      expect(parseWallClockSaoPaulo("2018-01-15T12:00:00")?.toISOString()).toBe(
        "2018-01-15T14:00:00.000Z",
      );
    });

    it("devolve null para inválida", () => {
      expect(parseWallClockSaoPaulo("")).toBeNull();
      expect(parseWallClockSaoPaulo(null)).toBeNull();
      expect(parseWallClockSaoPaulo("2026-02-30T10:00:00")).toBeNull();
      expect(parseWallClockSaoPaulo("lixo")).toBeNull();
    });
  });
});

describe("instante real (ISO com fuso)", () => {
  it("exibe sempre no fuso de Brasília, qualquer que seja o fuso do dispositivo", () => {
    expect(formatInstantBR("2026-12-18T02:30:00Z")).toBe(
      "17/12/2026, 23:30:00",
    );
    expect(formatInstantBR("2026-12-18T03:00:00Z")).toBe(
      "18/12/2026, 00:00:00",
    );
  });

  it("respeita um offset explícito no texto", () => {
    expect(formatInstantBR("2026-12-17T23:30:00-03:00")).toBe(
      "17/12/2026, 23:30:00",
    );
    expect(formatInstantBR("2026-12-18T02:30:00+00:00")).toBe(
      "17/12/2026, 23:30:00",
    );
  });

  it("aceita Date e timestamp numérico", () => {
    const instant = new Date("2026-12-18T02:30:00Z");
    expect(formatInstantBR(instant)).toBe("17/12/2026, 23:30:00");
    expect(formatInstantBR(instant.getTime())).toBe("17/12/2026, 23:30:00");
  });

  it("mostra '—' para inválido ou ausente", () => {
    for (const bad of [null, undefined, "", "nada", Number.NaN]) {
      expect(formatInstantBR(bad as string)).toBe("—");
    }
  });

  it("virada de ano em Brasília", () => {
    expect(
      formatInstantBR("2027-01-01T02:59:59Z", {
        day: "2-digit",
        month: "2-digit",
        year: "numeric",
      }),
    ).toBe("31/12/2026");
    expect(
      formatInstantBR("2027-01-01T03:00:00Z", {
        day: "2-digit",
        month: "2-digit",
        year: "numeric",
      }),
    ).toBe("01/01/2027");
  });

  describe("formatDateAutoBR (texto de natureza variável, ex.: data da NF-e)", () => {
    it("com offset explícito trata como instante e mostra o dia de Brasília", () => {
      expect(formatDateAutoBR("2026-12-18T02:30:00Z")).toBe("17/12/2026");
      expect(formatDateAutoBR("2026-12-17T23:30:00-03:00")).toBe("17/12/2026");
    });

    it("sem fuso, trata como data civil/hora de parede e não desloca o dia", () => {
      expect(formatDateAutoBR("2026-12-17")).toBe("17/12/2026");
      expect(formatDateAutoBR("2026-12-17T00:00:00")).toBe("17/12/2026");
    });

    it("ausente ou inválido vira '—'", () => {
      expect(formatDateAutoBR(null)).toBe("—");
      expect(formatDateAutoBR("")).toBe("—");
      expect(formatDateAutoBR("zzz")).toBe("—");
    });
  });
});
