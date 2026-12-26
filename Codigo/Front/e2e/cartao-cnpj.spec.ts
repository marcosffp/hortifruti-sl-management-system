/**
 * Importação de Cartão CNPJ no Chrome de verdade, contra o build de produção: valida que os
 * workers/WASM do OCR (servidos de /ocr) rodam sob a CSP e que o documento não sai do navegador.
 */
import { join } from "node:path";
import { expect, test } from "@playwright/test";

const PDF = join(__dirname, "fixtures", "cartao-cnpj.pdf");

test("importa o Cartão CNPJ, preenche o formulário e não envia nada", async ({
  page,
}) => {
  const violations: string[] = [];
  await page.addInitScript(() => {
    document.addEventListener("securitypolicyviolation", (event) => {
      console.error(`CSP ${event.violatedDirective} ${event.blockedURI}`);
    });
  });
  page.on("console", (msg) => {
    if (msg.text().startsWith("CSP ")) violations.push(msg.text());
  });
  const writes: string[] = [];
  page.on("request", (req) => {
    if (req.method() !== "GET") writes.push(`${req.method()} ${req.url()}`);
  });

  await page.goto("/comercio/clientes/novo");
  await expect(
    page.getByRole("heading", { name: "Importar Cartão CNPJ" }),
  ).toBeVisible();

  await page.getByLabel("Arquivo do Cartão CNPJ").setInputFiles(PDF);

  await expect(page.getByLabel(/Nome Completo/)).toHaveValue(
    "B2S SOLUCOES & EMPREENDIMENTOS LTDA",
    { timeout: 45_000 },
  );
  await expect(page.getByLabel(/Apelido/)).toHaveValue("B2S EMPREENDIMENTOS");
  await expect(page.getByLabel(/CPF\/CNPJ/)).toHaveValue("43.286.275/0001-46");
  await expect(page.getByLabel(/E-mail/)).toHaveValue("b2sadm2@gmail.com");
  await expect(page.getByLabel(/Telefone/)).toHaveValue("(31) 9261-0615");
  await expect(page.getByLabel(/^CEP/)).toHaveValue("33040-260");
  await expect(page.getByLabel(/Endereço \*/)).toHaveValue("AV BEIRA-RIO");
  await expect(page.getByLabel(/Número \*/)).toHaveValue("6830");
  await expect(page.getByLabel(/Cidade/)).toHaveValue("SANTA LUZIA");
  await expect(page.getByLabel(/Estado/)).toHaveValue("MG");

  // Continua na tela de cadastro, sem POST/PUT e sem tráfego de saída com o arquivo.
  expect(page.url()).toContain("/comercio/clientes/novo");
  expect(writes).toEqual([]);
  expect(violations).toEqual([]);
});

test("recusa arquivo que não é PDF", async ({ page }) => {
  await page.goto("/comercio/clientes/novo");
  await page.getByLabel("Arquivo do Cartão CNPJ").setInputFiles({
    name: "cartao.png",
    mimeType: "image/png",
    buffer: Buffer.from("png"),
  });
  await expect(page.getByText("Envie o Cartão CNPJ em PDF")).toBeVisible();
});
