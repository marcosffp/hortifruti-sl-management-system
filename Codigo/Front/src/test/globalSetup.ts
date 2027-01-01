// Fixa o fuso do processo de testes. O padrão é America/Sao_Paulo (o fuso real dos usuários do
// sistema). `TEST_TZ` permite rodar a MESMA suíte em outro fuso (ex.: `TEST_TZ=UTC npm test`) para
// provar que os utilitários de data não dependem do fuso da máquina: um defeito de "um dia a
// menos/mais" costuma aparecer só em um dos dois (UTC no CI, America/Sao_Paulo no usuário).
export const DEFAULT_TEST_TZ = "America/Sao_Paulo";

export default function setup() {
  process.env.TZ = process.env.TEST_TZ || DEFAULT_TEST_TZ;
}
