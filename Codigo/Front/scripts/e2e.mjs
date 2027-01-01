#!/usr/bin/env node
// Executa os testes de navegador em duas fases, uma depois da outra (nunca juntas):
//   1) projeto "paralelos" com E2E_WORKERS workers (padrão 2): arquivos que não usam o estado do backend simulado;
//   2) projeto "seriais" com 1 worker: arquivos que usam `/__reset`, `/__calls` etc.
// Argumentos extras (ex.: --reporter=list,junit) vão às duas fases. Com PLAYWRIGHT_JUNIT_OUTPUT_FILE definido, a
// fase serial grava em `<nome>-seriais.xml` e a paralela em `<nome>-paralelos.xml` (os dois somam 111 testes).
import { spawnSync } from "node:child_process";

const extras = process.argv.slice(2);
const workers = process.env.E2E_WORKERS || "2";
const junit = process.env.PLAYWRIGHT_JUNIT_OUTPUT_FILE;
let status = 0;

for (const [projeto, w] of [
  ["paralelos", workers],
  ["seriais", "1"],
]) {
  const env = { ...process.env };
  if (junit)
    env.PLAYWRIGHT_JUNIT_OUTPUT_FILE = junit.replace(
      /\.xml$/,
      `-${projeto}.xml`,
    );
  const r = spawnSync(
    "npx",
    ["playwright", "test", `--project=${projeto}`, `--workers=${w}`, ...extras],
    { stdio: "inherit", env },
  );
  // Roda as duas fases mesmo se a primeira falhar: o relatório mostra tudo de uma vez.
  if (r.status !== 0) status = r.status ?? 1;
}
process.exit(status);
