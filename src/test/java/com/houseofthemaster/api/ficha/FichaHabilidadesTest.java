package com.houseofthemaster.api.ficha;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.ResultActions;

import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Habilidades e Falhas no PATCH e no GET, item por item. Os eventos estão em FichaEventoTest. */
@SpringBootTest
@AutoConfigureMockMvc
class FichaHabilidadesTest extends FichaTestBase {

    private static final String ID_A = "3f0c1c1e-8a55-4d0e-9d0b-0d6a5b7f1a22";
    private static final String ID_B = "91ab7c3e-0f5d-4b7a-8f43-6c1f0f2f9b10";
    private static final String ID_C = "aaaaaaaa-bbbb-4ccc-8ddd-eeeeeeeeeeee";

    private static final String BASE = "{\"tipo\": \"PERICIA\", \"nome\": \"Furtividade\"}";

    @Autowired
    private JdbcTemplate jdbcTemplate;

    // ---------- Gravar e ler ----------

    @Test
    void fichaNovaTemAsDuasListasVazias() throws Exception {
        Mesa mesa = montarMesa();
        String ficha = criarFicha(mesa.jogador1(), mesa.campanhaId(), TipoFicha.PJ, "Ezra");

        conferirListasVazias(mesa.jogador1(), mesa, ficha);
    }

    @Test
    void adicionaHabilidadesEFalhaEOGetDevolveTudo() throws Exception {
        Mesa mesa = montarMesa();
        String ficha = criarFicha(mesa.jogador1(), mesa.campanhaId(), TipoFicha.PJ, "Ezra");

        ops(mesa.jogador1(), mesa, ficha, """
            {"campo": "habilidades.%s", "valor": {"nome": "Tiro Certeiro", "grau": "GRAU_2", "passiva": false,
              "base": {"tipo": "PERICIA", "nome": "Furtividade"}, "descricao": "Privilegiado no primeiro disparo."}},
            {"campo": "habilidades.%s", "valor": {"nome": "Pele Dura", "grau": "ESPECIAL", "passiva": true,
              "base": {"tipo": "ATRIBUTO", "nome": "CON"}, "descricao": "Aguenta."}},
            {"campo": "falhas.%s", "valor": {"nome": "Medo de altura", "grau": "GRAU_3", "descricao": "Trava."}}
            """.formatted(ID_A, ID_B, ID_C)).andExpect(status().isOk());

        getFicha(mesa.jogador1(), mesa.campanhaId(), ficha)
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.estado.habilidades", hasSize(2)))
            .andExpect(jsonPath("$.estado.habilidades[0].length()").value(7))
            .andExpect(jsonPath("$.estado.habilidades[0].id").value(ID_A))
            .andExpect(jsonPath("$.estado.habilidades[0].nome").value("Tiro Certeiro"))
            .andExpect(jsonPath("$.estado.habilidades[0].grau").value("GRAU_2"))
            .andExpect(jsonPath("$.estado.habilidades[0].passiva").value(false))
            .andExpect(jsonPath("$.estado.habilidades[0].base.length()").value(2))
            .andExpect(jsonPath("$.estado.habilidades[0].base.tipo").value("PERICIA"))
            .andExpect(jsonPath("$.estado.habilidades[0].base.nome").value("Furtividade"))
            .andExpect(jsonPath("$.estado.habilidades[0].descricao").value("Privilegiado no primeiro disparo."))
            .andExpect(jsonPath("$.estado.habilidades[1].id").value(ID_B))
            .andExpect(jsonPath("$.estado.habilidades[1].passiva").value(true))
            .andExpect(jsonPath("$.estado.habilidades[1].base.tipo").value("ATRIBUTO"))
            .andExpect(jsonPath("$.estado.habilidades[1].base.nome").value("CON"))
            .andExpect(jsonPath("$.estado.falhas", hasSize(1)))
            .andExpect(jsonPath("$.estado.falhas[0].length()").value(5))
            .andExpect(jsonPath("$.estado.falhas[0].id").value(ID_C))
            .andExpect(jsonPath("$.estado.falhas[0].nome").value("Medo de altura"))
            .andExpect(jsonPath("$.estado.falhas[0].grau").value("GRAU_3"))
            .andExpect(jsonPath("$.estado.falhas[0].descricao").value("Trava."));
    }

    @Test
    void editarSubstituiOItemInteiroNaMesmaPosicaoENovoVaiParaOFim() throws Exception {
        Mesa mesa = montarMesa();
        String ficha = criarFicha(mesa.jogador1(), mesa.campanhaId(), TipoFicha.PJ, "Ezra");
        op(mesa.jogador1(), mesa, ficha, "habilidades." + ID_A, """
            {"nome": "Antiga", "grau": "GRAU_3", "passiva": true, "base": %s, "descricao": "some na edição"}
            """.formatted(BASE)).andExpect(status().isOk());
        ops(mesa.jogador1(), mesa, ficha, adicionar(ID_B, "B") + "," + opFalha(ID_A, "F1") + "," + opFalha(ID_B, "F2"))
            .andExpect(status().isOk());

        ops(mesa.jogador1(), mesa, ficha, """
            {"campo": "habilidades.%s", "valor": {"nome": "Nova", "grau": "GRAU_1", "passiva": false,
              "base": {"tipo": "ATRIBUTO", "nome": "DES"}}},
            """.formatted(ID_A) + adicionar(ID_C, "C") + "," + opFalha(ID_A, "F1 editada")).andExpect(status().isOk());

        getFicha(mesa.jogador1(), mesa.campanhaId(), ficha)
            .andExpect(jsonPath("$.estado.habilidades[*].id", contains(ID_A, ID_B, ID_C)))
            .andExpect(jsonPath("$.estado.habilidades[*].nome", contains("Nova", "B", "C")))
            .andExpect(jsonPath("$.estado.habilidades[0].grau").value("GRAU_1"))
            .andExpect(jsonPath("$.estado.habilidades[0].passiva").value(false))
            .andExpect(jsonPath("$.estado.habilidades[0].base.tipo").value("ATRIBUTO"))
            .andExpect(jsonPath("$.estado.habilidades[0].base.nome").value("DES"))
            .andExpect(jsonPath("$.estado.habilidades[0].descricao").value(""))
            .andExpect(jsonPath("$.estado.falhas[*].nome", contains("F1 editada", "F2")));
    }

    @Test
    void removerTiraSoAqueleItemERemoverInexistenteNaoMudaNada() throws Exception {
        Mesa mesa = montarMesa();
        String ficha = criarFicha(mesa.jogador1(), mesa.campanhaId(), TipoFicha.PJ, "Ezra");
        ops(mesa.jogador1(), mesa, ficha, adicionar(ID_A, "A") + "," + adicionar(ID_B, "B") + ","
            + adicionar(ID_C, "C") + "," + opFalha(ID_B, "F")).andExpect(status().isOk());

        op(mesa.jogador1(), mesa, ficha, "habilidades." + ID_B, "null").andExpect(status().isOk());

        getFicha(mesa.jogador1(), mesa.campanhaId(), ficha)
            .andExpect(jsonPath("$.estado.habilidades[*].id", contains(ID_A, ID_C)))
            .andExpect(jsonPath("$.estado.falhas[*].id", contains(ID_B)));

        String antes = corpo(mesa.jogador1(), mesa, ficha);
        op(mesa.jogador1(), mesa, ficha, "habilidades." + ID_B, "null").andExpect(status().isOk());
        op(mesa.jogador1(), mesa, ficha, "falhas." + ID_A, "null").andExpect(status().isOk());
        assertThat(corpo(mesa.jogador1(), mesa, ficha)).isEqualTo(antes);
    }

    @Test
    void reenviarAMesmaOpNaoDuplica() throws Exception {
        Mesa mesa = montarMesa();
        String ficha = criarFicha(mesa.jogador1(), mesa.campanhaId(), TipoFicha.PJ, "Ezra");
        String adicoes = adicionar(ID_A, "A") + "," + opFalha(ID_A, "F");

        ops(mesa.jogador1(), mesa, ficha, adicoes).andExpect(status().isOk());
        String antes = corpo(mesa.jogador1(), mesa, ficha);
        ops(mesa.jogador1(), mesa, ficha, adicoes).andExpect(status().isOk());
        ops(mesa.jogador1(), mesa, ficha, adicoes + "," + adicoes).andExpect(status().isOk());

        assertThat(corpo(mesa.jogador1(), mesa, ficha)).isEqualTo(antes);
        getFicha(mesa.jogador1(), mesa.campanhaId(), ficha)
            .andExpect(jsonPath("$.estado.habilidades", hasSize(1)))
            .andExpect(jsonPath("$.estado.falhas", hasSize(1)));
    }

    @Test
    void removerEReadicionarOItemIdenticoNoMesmoPatchMandaParaOFim() throws Exception {
        Mesa mesa = montarMesa();
        String ficha = criarFicha(mesa.jogador1(), mesa.campanhaId(), TipoFicha.PJ, "Ezra");
        ops(mesa.jogador1(), mesa, ficha, adicionar(ID_A, "A") + "," + adicionar(ID_B, "B"))
            .andExpect(status().isOk());

        ops(mesa.jogador1(), mesa, ficha, remover(ID_A) + "," + adicionar(ID_A, "A")).andExpect(status().isOk());

        getFicha(mesa.jogador1(), mesa.campanhaId(), ficha)
            .andExpect(jsonPath("$.estado.habilidades[*].id", contains(ID_B, ID_A)));
    }

    @Test
    void descricaoAusenteOuNulaGravaVazioEEspacosDasPontasSaem() throws Exception {
        Mesa mesa = montarMesa();
        String ficha = criarFicha(mesa.jogador1(), mesa.campanhaId(), TipoFicha.PJ, "Ezra");

        ops(mesa.jogador1(), mesa, ficha, """
            {"campo": "habilidades.%1$s", "valor": {"nome": "A", "grau": "GRAU_3", "passiva": false, "base": %4$s}},
            {"campo": "habilidades.%2$s", "valor": {"nome": "B", "grau": "GRAU_3", "passiva": false, "base": %4$s,
              "descricao": null}},
            {"campo": "habilidades.%3$s", "valor": {"nome": "  Tiro  Certeiro ", "grau": "GRAU_3", "passiva": false,
              "base": %4$s, "descricao": "  linha 1\\n\\n linha 2 \\n"}},
            {"campo": "falhas.%1$s", "valor": {"nome": " Medo ", "grau": "GRAU_3"}},
            {"campo": "falhas.%2$s", "valor": {"nome": "F", "grau": "GRAU_3", "descricao": null}},
            {"campo": "falhas.%3$s", "valor": {"nome": "F", "grau": "GRAU_3", "descricao": " a\\nb "}}
            """.formatted(ID_A, ID_B, ID_C, BASE)).andExpect(status().isOk());

        getFicha(mesa.jogador1(), mesa.campanhaId(), ficha)
            .andExpect(jsonPath("$.estado.habilidades[*].descricao", contains("", "", "linha 1\n\n linha 2")))
            .andExpect(jsonPath("$.estado.habilidades[2].nome").value("Tiro  Certeiro"))
            .andExpect(jsonPath("$.estado.falhas[*].descricao", contains("", "", "a\nb")))
            .andExpect(jsonPath("$.estado.falhas[0].nome").value("Medo"));
    }

    // ---------- Efeito ----------

    @Test
    void efeitoEDescricaoSaoGravadosSemTrocarUmPeloOutro() throws Exception {
        Mesa mesa = montarMesa();
        String ficha = criarFicha(mesa.jogador1(), mesa.campanhaId(), TipoFicha.PJ, "Ezra");

        ops(mesa.jogador1(), mesa, ficha, opTextos("habilidades", ID_A, "\"história H\"", "\"regra H\"") + ","
            + opTextos("falhas", ID_A, "\"história F\"", "\"regra F\"")).andExpect(status().isOk());

        getFicha(mesa.jogador1(), mesa.campanhaId(), ficha)
            .andExpect(jsonPath("$.estado.habilidades[0].descricao").value("história H"))
            .andExpect(jsonPath("$.estado.habilidades[0].efeito").value("regra H"))
            .andExpect(jsonPath("$.estado.falhas[0].descricao").value("história F"))
            .andExpect(jsonPath("$.estado.falhas[0].efeito").value("regra F"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"habilidades", "falhas"})
    void efeitoAusenteOuNuloGravaVazioEEspacosDasPontasSaem(String lista) throws Exception {
        Mesa mesa = montarMesa();
        String ficha = criarFicha(mesa.jogador1(), mesa.campanhaId(), TipoFicha.PJ, "Ezra");

        ops(mesa.jogador1(), mesa, ficha, opTextos(lista, ID_A, "\"d\"", null) + ","
            + opTextos(lista, ID_B, "\"d\"", "null") + ","
            + opTextos(lista, ID_C, "\"d\"", "\"  linha 1\\n\\n linha 2 \\n\"")).andExpect(status().isOk());

        getFicha(mesa.jogador1(), mesa.campanhaId(), ficha)
            .andExpect(jsonPath("$.estado." + lista + "[*].efeito", contains("", "", "linha 1\n\n linha 2")))
            .andExpect(jsonPath("$.estado." + lista + "[*].descricao", contains("d", "d", "d")));
    }

    @ParameterizedTest
    @ValueSource(strings = {"habilidades", "falhas"})
    void efeitoEDescricaoTemCadaUmOSeuLimiteDe2000(String lista) throws Exception {
        Mesa mesa = montarMesa();
        String ficha = criarFicha(mesa.jogador1(), mesa.campanhaId(), TipoFicha.PJ, "Ezra");
        String descricao = "d".repeat(2000);
        String efeito = "e".repeat(2000);

        ops(mesa.jogador1(), mesa, ficha, opTextos(lista, ID_A, null, "\"" + efeito + "e\""))
            .andExpect(status().isBadRequest())
            .andExpect(content().string(containsString("efeito: deve ter no máximo 2000")));
        conferirListasVazias(mesa.jogador1(), mesa, ficha);

        ops(mesa.jogador1(), mesa, ficha,
            opTextos(lista, ID_A, "\"" + descricao + "\"", "\"  " + efeito + "  \""))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.estado." + lista + "[0].descricao").value(descricao))
            .andExpect(jsonPath("$.estado." + lista + "[0].efeito").value(efeito));
    }

    @ParameterizedTest
    @ValueSource(strings = {"habilidades", "falhas"})
    void editarSoComDescricaoApagaOEfeitoAnterior(String lista) throws Exception {
        Mesa mesa = montarMesa();
        String ficha = criarFicha(mesa.jogador1(), mesa.campanhaId(), TipoFicha.PJ, "Ezra");
        ops(mesa.jogador1(), mesa, ficha, opTextos(lista, ID_A, "\"antes\"", "\"some na edição\""))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.estado." + lista + "[0].efeito").value("some na edição"));

        ops(mesa.jogador1(), mesa, ficha, opTextos(lista, ID_A, "\"depois\"", null)).andExpect(status().isOk());

        getFicha(mesa.jogador1(), mesa.campanhaId(), ficha)
            .andExpect(jsonPath("$.estado." + lista + "[0].descricao").value("depois"))
            .andExpect(jsonPath("$.estado." + lista + "[0].efeito").value(""));
    }

    @Test
    void itemAntigoSemAChaveEfeitoAbreComVazioEAceitaEdicao() throws Exception {
        Mesa mesa = montarMesa();
        String ficha = criarFicha(mesa.jogador1(), mesa.campanhaId(), TipoFicha.PJ, "Ezra");
        // direto no banco, para a chave faltar de verdade
        assertThat(jdbcTemplate.update("update ficha set estado = ? format json where id = ?", """
            {"habilidades": [{"id": "%1$s", "nome": "H", "grau": "GRAU_2", "passiva": false, "base": %2$s,
              "descricao": "dh"}],
             "falhas": [{"id": "%1$s", "nome": "F", "grau": "GRAU_3", "descricao": "df"}]}
            """.formatted(ID_A, BASE), UUID.fromString(ficha))).isEqualTo(1);

        getFicha(mesa.jogador1(), mesa.campanhaId(), ficha)
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.estado.habilidades[0].descricao").value("dh"))
            .andExpect(jsonPath("$.estado.habilidades[0].efeito").value(""))
            .andExpect(jsonPath("$.estado.falhas[0].descricao").value("df"))
            .andExpect(jsonPath("$.estado.falhas[0].efeito").value(""));

        ops(mesa.jogador1(), mesa, ficha, opTextos("habilidades", ID_A, "\"dh\"", "\"eh\"") + ","
            + opTextos("falhas", ID_A, "\"df\"", "\"ef\"")).andExpect(status().isOk());

        getFicha(mesa.jogador1(), mesa.campanhaId(), ficha)
            .andExpect(jsonPath("$.estado.habilidades[*].efeito", contains("eh")))
            .andExpect(jsonPath("$.estado.habilidades[*].descricao", contains("dh")))
            .andExpect(jsonPath("$.estado.falhas[*].efeito", contains("ef")))
            .andExpect(jsonPath("$.estado.falhas[*].descricao", contains("df")));
    }

    @Test
    void mesmoIdNasDuasListasSaoItensIndependentes() throws Exception {
        Mesa mesa = montarMesa();
        String ficha = criarFicha(mesa.jogador1(), mesa.campanhaId(), TipoFicha.PJ, "Ezra");
        ops(mesa.jogador1(), mesa, ficha, adicionar(ID_A, "H") + "," + opFalha(ID_A, "F")).andExpect(status().isOk());

        op(mesa.jogador1(), mesa, ficha, "habilidades." + ID_A, "null").andExpect(status().isOk());

        getFicha(mesa.jogador1(), mesa.campanhaId(), ficha)
            .andExpect(jsonPath("$.estado.habilidades", hasSize(0)))
            .andExpect(jsonPath("$.estado.falhas[*].nome", contains("F")));
    }

    @Test
    void estadoAntigoSemAsDuasChavesAbreEAceitaPatch() throws Exception {
        Mesa mesa = montarMesa();
        String ficha = criarFicha(mesa.jogador1(), mesa.campanhaId(), TipoFicha.PJ, "Ezra");
        // direto no banco, para as chaves faltarem de verdade (pela entidade seriam gravadas como null)
        assertThat(jdbcTemplate.update("update ficha set estado = ? format json where id = ?",
            "{\"atuais\": {\"PV\": 7}}", UUID.fromString(ficha))).isEqualTo(1);

        getFicha(mesa.jogador1(), mesa.campanhaId(), ficha)
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.estado.atuais.PV").value(7));

        // remover com a lista ausente não é erro
        op(mesa.jogador1(), mesa, ficha, "falhas." + ID_A, "null").andExpect(status().isOk());
        ops(mesa.jogador1(), mesa, ficha, adicionar(ID_A, "H") + "," + opFalha(ID_B, "F")).andExpect(status().isOk());

        getFicha(mesa.jogador1(), mesa.campanhaId(), ficha)
            .andExpect(jsonPath("$.estado.atuais.PV").value(7))
            .andExpect(jsonPath("$.estado.habilidades[*].nome", contains("H")))
            .andExpect(jsonPath("$.estado.falhas[*].nome", contains("F")));
    }

    @ParameterizedTest
    @EnumSource(Raca.class)
    void grauUnicoEPericiaOlfatoSaoAceitosEmQualquerRaca(Raca raca) throws Exception {
        Mesa mesa = montarMesa();
        String ficha = criarFicha(mesa.jogador1(), mesa.campanhaId(), TipoFicha.PJ, "Ezra");
        op(mesa.jogador1(), mesa, ficha, "raca", "\"" + raca + "\"").andExpect(status().isOk());

        op(mesa.jogador1(), mesa, ficha, "habilidades." + ID_A, """
            {"nome": "Lenda", "grau": "UNICO", "passiva": true, "base": {"tipo": "PERICIA", "nome": "Olfato"}}
            """)
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.estado.habilidades[0].grau").value("UNICO"))
            .andExpect(jsonPath("$.estado.habilidades[0].base.nome").value("Olfato"));
    }

    // ---------- Validação ----------

    /** %B = base válida. */
    @ParameterizedTest(name = "[{index}] {0} = {1}")
    @CsvSource(delimiter = '|', quoteCharacter = '`', textBlock = """
        habilidades | {"grau": "GRAU_2", "passiva": false, "base": %B}
        habilidades | {"nome": null, "grau": "GRAU_2", "passiva": false, "base": %B}
        habilidades | {"nome": "", "grau": "GRAU_2", "passiva": false, "base": %B}
        habilidades | {"nome": "   ", "grau": "GRAU_2", "passiva": false, "base": %B}
        habilidades | {"nome": 5, "grau": "GRAU_2", "passiva": false, "base": %B}
        habilidades | {"nome": "a\\u0000b", "grau": "GRAU_2", "passiva": false, "base": %B}
        habilidades | {"nome": "\\u0000", "grau": "GRAU_2", "passiva": false, "base": %B}
        habilidades | {"nome": "A", "grau": "GRAU_2", "passiva": false, "base": %B, "descricao": "a\\u0000b"}
        habilidades | {"nome": "A", "grau": "GRAU_2", "passiva": false, "base": %B, "descricao": 5}
        habilidades | {"nome": "A", "grau": "GRAU_2", "passiva": false, "base": %B, "descricao": ["x"]}
        habilidades | {"nome": "A", "grau": "GRAU_2", "passiva": false, "base": %B, "efeito": "a\\u0000b"}
        habilidades | {"nome": "A", "grau": "GRAU_2", "passiva": false, "base": %B, "efeito": 5}
        habilidades | {"nome": "A", "grau": "GRAU_2", "passiva": false, "base": %B, "efeito": ["x"]}
        habilidades | {"nome": "A", "passiva": false, "base": %B}
        habilidades | {"nome": "A", "grau": null, "passiva": false, "base": %B}
        habilidades | {"nome": "A", "grau": "GRAU_4", "passiva": false, "base": %B}
        habilidades | {"nome": "A", "grau": "grau_2", "passiva": false, "base": %B}
        habilidades | {"nome": "A", "grau": 2, "passiva": false, "base": %B}
        habilidades | {"nome": "A", "grau": "GRAU_2", "base": %B}
        habilidades | {"nome": "A", "grau": "GRAU_2", "passiva": null, "base": %B}
        habilidades | {"nome": "A", "grau": "GRAU_2", "passiva": "true", "base": %B}
        habilidades | {"nome": "A", "grau": "GRAU_2", "passiva": 1, "base": %B}
        habilidades | {"nome": "A", "grau": "GRAU_2", "passiva": false}
        habilidades | {"nome": "A", "grau": "GRAU_2", "passiva": false, "base": null}
        habilidades | {"nome": "A", "grau": "GRAU_2", "passiva": false, "base": "Furtividade"}
        habilidades | {"nome": "A", "grau": "GRAU_2", "passiva": false, "base": ["PERICIA", "Furtividade"]}
        habilidades | {"nome": "A", "grau": "GRAU_2", "passiva": false, "base": {"nome": "Furtividade"}}
        habilidades | {"nome": "A", "grau": "GRAU_2", "passiva": false, "base": {"tipo": null, "nome": "Furtividade"}}
        habilidades | {"nome": "A", "grau": "GRAU_2", "passiva": false, "base": {"tipo": "PERICIA"}}
        habilidades | {"nome": "A", "grau": "GRAU_2", "passiva": false, "base": {"tipo": "PERICIA", "nome": null}}
        habilidades | {"nome": "A", "grau": "GRAU_2", "passiva": false, "base": {"tipo": "PERICIA", "nome": "Furtividade", "valor": 1}}
        habilidades | {"nome": "A", "grau": "GRAU_2", "passiva": false, "base": {"tipo": "PERICIA", "nome": "Atletismo"}}
        habilidades | {"nome": "A", "grau": "GRAU_2", "passiva": false, "base": {"tipo": "PERICIA", "nome": "furtividade"}}
        habilidades | {"nome": "A", "grau": "GRAU_2", "passiva": false, "base": {"tipo": "PERICIA", "nome": "DES"}}
        habilidades | {"nome": "A", "grau": "GRAU_2", "passiva": false, "base": {"tipo": "ATRIBUTO", "nome": "SRT"}}
        habilidades | {"nome": "A", "grau": "GRAU_2", "passiva": false, "base": {"tipo": "ATRIBUTO", "nome": "Furtividade"}}
        habilidades | {"nome": "A", "grau": "GRAU_2", "passiva": false, "base": {"tipo": "RACA", "nome": "Furtividade"}}
        habilidades | {"nome": "A", "grau": "GRAU_2", "passiva": false, "base": {"tipo": "pericia", "nome": "Furtividade"}}
        habilidades | {"nome": "A", "grau": "GRAU_2", "passiva": false, "base": %B, "custo": 2}
        habilidades | {"id": "91ab7c3e-0f5d-4b7a-8f43-6c1f0f2f9b10", "nome": "A", "grau": "GRAU_2", "passiva": false, "base": %B}
        habilidades | {"id": null, "nome": "A", "grau": "GRAU_2", "passiva": false, "base": %B}
        habilidades | {}
        habilidades | [{"nome": "A", "grau": "GRAU_2", "passiva": false, "base": %B}]
        habilidades | "Tiro Certeiro"
        habilidades | 1
        habilidades | true
        falhas      | {"grau": "GRAU_3"}
        falhas      | {"nome": "  ", "grau": "GRAU_3"}
        falhas      | {"nome": "a\\u0000b", "grau": "GRAU_3"}
        falhas      | {"nome": "A", "grau": "GRAU_3", "descricao": "\\u0000"}
        falhas      | {"nome": "A", "grau": "GRAU_3", "efeito": "a\\u0000b"}
        falhas      | {"nome": "A", "grau": "GRAU_3", "efeito": 5}
        falhas      | {"nome": "A", "grau": "GRAU_3", "efeito": ["x"]}
        falhas      | {"nome": "A"}
        falhas      | {"nome": "A", "grau": "grau_3"}
        falhas      | {"nome": "A", "grau": "UNICO"}
        falhas      | {"nome": "A", "grau": "GRAU_3", "passiva": false}
        falhas      | {"nome": "A", "grau": "GRAU_3", "passiva": null}
        falhas      | {"nome": "A", "grau": "GRAU_3", "base": %B}
        falhas      | {"nome": "A", "grau": "GRAU_3", "custo": 2}
        falhas      | {"id": "91ab7c3e-0f5d-4b7a-8f43-6c1f0f2f9b10", "nome": "A", "grau": "GRAU_3"}
        falhas      | {"id": null, "nome": "A", "grau": "GRAU_3"}
        falhas      | []
        falhas      | "Medo"
        falhas      | 1
        """)
    void itemInvalidoRetorna400SemAlterarAFicha(String lista, String valor) throws Exception {
        Mesa mesa = montarMesa();
        String ficha = criarFicha(mesa.jogador1(), mesa.campanhaId(), TipoFicha.PJ, "Ezra");

        op(mesa.jogador1(), mesa, ficha, lista + "." + ID_A, valor.replace("%B", BASE))
            .andExpect(status().isBadRequest())
            .andExpect(content().string(containsString("ops[0]")));

        conferirListasVazias(mesa.jogador1(), mesa, ficha);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", ".", ".abc", ".3F0C1C1E-8A55-4D0E-9D0B-0D6A5B7F1A22",
        ".3f0c1c1e8a554d0e9d0b0d6a5b7f1a22", "." + ID_A + ".grau", "." + ID_A + ".", "." + ID_A + " "})
    void caminhoInvalidoRetorna400(String sufixo) throws Exception {
        Mesa mesa = montarMesa();
        String ficha = criarFicha(mesa.jogador1(), mesa.campanhaId(), TipoFicha.PJ, "Ezra");

        for (String valor : new String[] {itemHabilidade("A"), "null", "\"GRAU_1\"", "[]"}) {
            op(mesa.jogador1(), mesa, ficha, "habilidades" + sufixo, valor).andExpect(status().isBadRequest());
        }
        for (String valor : new String[] {itemFalha("A"), "null", "\"GRAU_1\"", "[]"}) {
            op(mesa.jogador1(), mesa, ficha, "falhas" + sufixo, valor).andExpect(status().isBadRequest());
        }

        conferirListasVazias(mesa.jogador1(), mesa, ficha);
    }

    @Test
    void idDoCorpoIgualAoDoCaminhoPassa() throws Exception {
        Mesa mesa = montarMesa();
        String ficha = criarFicha(mesa.jogador1(), mesa.campanhaId(), TipoFicha.PJ, "Ezra");

        op(mesa.jogador1(), mesa, ficha, "falhas." + ID_A,
            "{\"id\": \"" + ID_A + "\", \"nome\": \"Medo\", \"grau\": \"GRAU_3\"}")
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.estado.falhas[0].id").value(ID_A));
    }

    @ParameterizedTest
    @ValueSource(strings = {"habilidades", "falhas"})
    void limitesDeNomeEDescricaoSemContarOsEspacosDasPontas(String lista) throws Exception {
        Mesa mesa = montarMesa();
        String ficha = criarFicha(mesa.jogador1(), mesa.campanhaId(), TipoFicha.PJ, "Ezra");
        String nome = "n".repeat(80);
        String descricao = "d".repeat(2000);
        String extras = lista.equals("falhas") ? "" : ", \"passiva\": false, \"base\": " + BASE;
        String modelo = "{\"nome\": \"%s\", \"grau\": \"GRAU_3\", \"descricao\": \"%s\"" + extras + "}";

        op(mesa.jogador1(), mesa, ficha, lista + "." + ID_A, modelo.formatted(nome + "n", ""))
            .andExpect(status().isBadRequest());
        op(mesa.jogador1(), mesa, ficha, lista + "." + ID_A, modelo.formatted("A", descricao + "d"))
            .andExpect(status().isBadRequest());
        conferirListasVazias(mesa.jogador1(), mesa, ficha);

        op(mesa.jogador1(), mesa, ficha, lista + "." + ID_A,
            modelo.formatted("  " + nome + "  ", "  " + descricao + "  "))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.estado." + lista + "[0].nome").value(nome))
            .andExpect(jsonPath("$.estado." + lista + "[0].descricao").value(descricao));
    }

    @ParameterizedTest
    @ValueSource(strings = {"habilidades", "falhas"})
    void tetoDe50ItensSegueAOrdemDasOps(String lista) throws Exception {
        Mesa mesa = montarMesa();
        String ficha = criarFicha(mesa.jogador1(), mesa.campanhaId(), TipoFicha.PJ, "Ezra");
        String item = lista.equals("falhas") ? itemFalha("X") : itemHabilidade("X");
        String novo = opJson(lista + "." + ID_A, item);
        String remocao = opJson(lista + "." + idNumero(1), "null");

        // 51 num PATCH só: nenhuma entra
        ops(mesa.jogador1(), mesa, ficha, itens(lista, item, 51))
            .andExpect(status().isBadRequest())
            .andExpect(content().string(containsString("ops[50]")));
        conferirListasVazias(mesa.jogador1(), mesa, ficha);

        ops(mesa.jogador1(), mesa, ficha, itens(lista, item, 50))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.estado." + lista, hasSize(50)));
        String cheia = corpo(mesa.jogador1(), mesa, ficha);

        ops(mesa.jogador1(), mesa, ficha, novo).andExpect(status().isBadRequest());
        ops(mesa.jogador1(), mesa, ficha, novo + "," + remocao)
            .andExpect(status().isBadRequest())
            .andExpect(content().string(containsString("ops[0]")));
        // remover um que não existe não abre vaga
        ops(mesa.jogador1(), mesa, ficha, opJson(lista + "." + ID_B, "null") + "," + novo)
            .andExpect(status().isBadRequest());
        assertThat(corpo(mesa.jogador1(), mesa, ficha)).isEqualTo(cheia);

        // editar um dos 50 passa, e a outra lista tem a sua própria conta
        ops(mesa.jogador1(), mesa, ficha, opJson(lista + "." + idNumero(7), item.replace("\"X\"", "\"Editado\""))
            + "," + (lista.equals("falhas") ? adicionar(ID_C, "H") : opFalha(ID_C, "F")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.estado." + lista, hasSize(50)))
            .andExpect(jsonPath("$.estado." + lista + "[6].nome").value("Editado"));

        ops(mesa.jogador1(), mesa, ficha, remocao + "," + novo)
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.estado." + lista, hasSize(50)))
            .andExpect(jsonPath("$.estado." + lista + "[0].id").value(idNumero(2)))
            .andExpect(jsonPath("$.estado." + lista + "[49].id").value(ID_A));
    }

    @Test
    void opInvalidaNoMeioNaoAplicaNenhuma() throws Exception {
        Mesa mesa = montarMesa();
        String ficha = criarFicha(mesa.jogador1(), mesa.campanhaId(), TipoFicha.PJ, "Ezra");
        ops(mesa.jogador1(), mesa, ficha, adicionar(ID_A, "A")).andExpect(status().isOk());
        String antes = corpo(mesa.jogador1(), mesa, ficha);

        ops(mesa.jogador1(), mesa, ficha, remover(ID_A) + "," + adicionar(ID_B, "B") + ","
            + opJson("falhas." + ID_A, "{\"nome\": \"F\", \"grau\": \"UNICO\"}") + "," + opFalha(ID_B, "F")
            + ", {\"campo\": \"atuais.PV\", \"valor\": 1}")
            .andExpect(status().isBadRequest())
            .andExpect(content().string(containsString("ops[2]")));

        assertThat(corpo(mesa.jogador1(), mesa, ficha)).isEqualTo(antes);
    }

    // ---------- Raça ----------

    @ParameterizedTest
    @EnumSource(value = Raca.class, names = "CACADOR", mode = EnumSource.Mode.EXCLUDE)
    void trocarDeRacaNaoMudaAsListas(Raca raca) throws Exception {
        Mesa mesa = montarMesa();
        String ficha = criarFicha(mesa.jogador1(), mesa.campanhaId(), TipoFicha.PJ, "Ezra");
        ops(mesa.jogador1(), mesa, ficha, "{\"campo\": \"raca\", \"valor\": \"CACADOR\"}," + adicionar(ID_A, "A")
            + "," + adicionar(ID_B, "B") + "," + opFalha(ID_C, "F")).andExpect(status().isOk());

        op(mesa.jogador1(), mesa, ficha, "raca", "\"" + raca + "\"").andExpect(status().isOk());

        getFicha(mesa.jogador1(), mesa.campanhaId(), ficha)
            .andExpect(jsonPath("$.raca").value(raca.name()))
            .andExpect(jsonPath("$.estado.habilidades[*].nome", contains("A", "B")))
            .andExpect(jsonPath("$.estado.falhas[*].nome", contains("F")));
    }

    @Test
    void racaERemocaoNoMesmoPatchSaoAtomicas() throws Exception {
        Mesa mesa = montarMesa();
        String ficha = criarFicha(mesa.jogador1(), mesa.campanhaId(), TipoFicha.PJ, "Ezra");
        ops(mesa.jogador1(), mesa, ficha, adicionar(ID_A, "A") + "," + adicionar(ID_B, "B"))
            .andExpect(status().isOk());
        String antes = corpo(mesa.jogador1(), mesa, ficha);
        String troca = "{\"campo\": \"raca\", \"valor\": \"VAMPIRO\"}," + remover(ID_A);

        ops(mesa.jogador1(), mesa, ficha, troca + ", {\"campo\": \"habilidades.abc\", \"valor\": null}")
            .andExpect(status().isBadRequest());
        assertThat(corpo(mesa.jogador1(), mesa, ficha)).isEqualTo(antes);

        ops(mesa.jogador1(), mesa, ficha, troca).andExpect(status().isOk());
        getFicha(mesa.jogador1(), mesa.campanhaId(), ficha)
            .andExpect(jsonPath("$.raca").value("VAMPIRO"))
            .andExpect(jsonPath("$.estado.atributos.FOR").value(120))
            .andExpect(jsonPath("$.estado.habilidades[*].id", contains(ID_B)));
    }

    // ---------- Permissões ----------

    @Test
    void permissoesDeHabilidadesEFalhas() throws Exception {
        Mesa mesa = montarMesa();
        String pj = criarFicha(mesa.jogador1(), mesa.campanhaId(), TipoFicha.PJ, "Ezra");
        String npc = criarFicha(mesa.mestre(), mesa.campanhaId(), TipoFicha.NPC, "Conde");
        String adicoes = adicionar(ID_A, "A") + "," + opFalha(ID_A, "F");

        ops(mesa.mestre(), mesa, pj, adicoes).andExpect(status().isForbidden());
        ops(mesa.jogador2(), mesa, pj, adicoes).andExpect(status().isNotFound());
        ops(registrarELogar("Outro", "outro@email.com"), mesa, pj, adicoes).andExpect(status().isNotFound());
        conferirListasVazias(mesa.jogador1(), mesa, pj);

        ops(mesa.mestre(), mesa, npc, adicoes)
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.estado.habilidades", hasSize(1)))
            .andExpect(jsonPath("$.estado.falhas", hasSize(1)));
        ops(mesa.jogador1(), mesa, npc, adicoes).andExpect(status().isNotFound());
    }

    // ---------- Auxiliares ----------

    private void conferirListasVazias(String token, Mesa mesa, String ficha) throws Exception {
        getFicha(token, mesa.campanhaId(), ficha)
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.estado.habilidades").isArray())
            .andExpect(jsonPath("$.estado.habilidades", hasSize(0)))
            .andExpect(jsonPath("$.estado.falhas").isArray())
            .andExpect(jsonPath("$.estado.falhas", hasSize(0)));
    }

    private String corpo(String token, Mesa mesa, String ficha) throws Exception {
        return getFicha(token, mesa.campanhaId(), ficha)
            .andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
    }

    private static String itemHabilidade(String nome) {
        return "{\"nome\": \"%s\", \"grau\": \"GRAU_2\", \"passiva\": false, \"base\": %s}".formatted(nome, BASE);
    }

    private static String itemFalha(String nome) {
        return "{\"nome\": \"%s\", \"grau\": \"GRAU_3\"}".formatted(nome);
    }

    /** Op com um item válido; descricaoJson e efeitoJson são o JSON do valor, ou null (Java) para não mandar o campo. */
    private static String opTextos(String lista, String id, String descricaoJson, String efeitoJson) {
        String item = lista.equals("falhas") ? itemFalha("X") : itemHabilidade("X");
        String textos = (descricaoJson == null ? "" : ", \"descricao\": " + descricaoJson)
            + (efeitoJson == null ? "" : ", \"efeito\": " + efeitoJson);
        return opJson(lista + "." + id, item.substring(0, item.length() - 1) + textos + "}");
    }

    private static String opJson(String campo, String valorJson) {
        return "{\"campo\": \"%s\", \"valor\": %s}".formatted(campo, valorJson);
    }

    private static String adicionar(String id, String nome) {
        return opJson("habilidades." + id, itemHabilidade(nome));
    }

    private static String remover(String id) {
        return opJson("habilidades." + id, "null");
    }

    private static String opFalha(String id, String nome) {
        return opJson("falhas." + id, itemFalha(nome));
    }

    private static String idNumero(int numero) {
        return "00000000-0000-4000-8000-%012d".formatted(numero);
    }

    private static String itens(String lista, String item, int quantidade) {
        return IntStream.rangeClosed(1, quantidade)
            .mapToObj(i -> opJson(lista + "." + idNumero(i), item))
            .collect(Collectors.joining(","));
    }

    private ResultActions op(String token, Mesa mesa, String ficha, String campo, String valorJson) throws Exception {
        return ops(token, mesa, ficha, opJson(campo, valorJson));
    }

    private ResultActions ops(String token, Mesa mesa, String ficha, String ops) throws Exception {
        return patchFicha(token, mesa.campanhaId(), ficha, "{\"ops\": [" + ops + "]}");
    }
}
