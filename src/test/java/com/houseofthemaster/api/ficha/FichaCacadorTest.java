package com.houseofthemaster.api.ficha;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.ResultActions;

import java.util.Collections;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Campos do Caçador no PATCH e no GET: papelCacador, marca e abates. Os eventos estão em FichaEventoTest. */
@SpringBootTest
@AutoConfigureMockMvc
class FichaCacadorTest extends FichaTestBase {

    private static final String OPS_DO_CONTRATO = """
        {"campo": "papelCacador", "valor": "RASTREADOR"},
        {"campo": "abates.vampiros", "valor": 1},
        {"campo": "marca.nivel", "valor": 1},
        {"campo": "marca.runas", "valor": ["Ehwaz invertida"]},
        {"campo": "marca.regeneracao", "valor": 10}
        """;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    // ---------- Gravar e ler ----------

    @Test
    void fichaNovaTemOsValoresIniciais() throws Exception {
        Mesa mesa = montarMesa();
        String ficha = criarFicha(mesa.jogador1(), mesa.campanhaId(), TipoFicha.PJ, "Ezra");

        conferirValoresIniciais(getFicha(mesa.jogador1(), mesa.campanhaId(), ficha));
    }

    @Test
    void patchDoContratoGravaEOGetDevolve() throws Exception {
        Mesa mesa = montarMesa();
        String ficha = criarCacador(mesa.jogador1(), mesa, TipoFicha.PJ);

        ops(mesa.jogador1(), mesa, ficha, OPS_DO_CONTRATO).andExpect(status().isOk());

        getFicha(mesa.jogador1(), mesa.campanhaId(), ficha)
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.estado.papelCacador").value("RASTREADOR"))
            .andExpect(jsonPath("$.estado.abates.vampiros").value(1))
            .andExpect(jsonPath("$.estado.marca.nivel").value(1))
            .andExpect(jsonPath("$.estado.marca.runas", contains("Ehwaz invertida")))
            .andExpect(jsonPath("$.estado.marca.regeneracao").value(10));
    }

    @Test
    void runasSubstituemAListaInteira() throws Exception {
        Mesa mesa = montarMesa();
        String ficha = criarFicha(mesa.jogador1(), mesa.campanhaId(), TipoFicha.PJ, "Ezra");

        op(mesa.jogador1(), mesa, ficha, "marca.runas", "[\"Raidho\"]").andExpect(status().isOk());
        op(mesa.jogador1(), mesa, ficha, "marca.runas", "[\"  Ehwaz invertida \", \"Algiz\", \"Ehwaz invertida\"]")
            .andExpect(status().isOk());
        getFicha(mesa.jogador1(), mesa.campanhaId(), ficha)
            .andExpect(jsonPath("$.estado.marca.runas", contains("Ehwaz invertida", "Algiz", "Ehwaz invertida")));

        op(mesa.jogador1(), mesa, ficha, "marca.runas", "[]").andExpect(status().isOk());
        getFicha(mesa.jogador1(), mesa.campanhaId(), ficha)
            .andExpect(jsonPath("$.estado.marca.runas", hasSize(0)));
    }

    @Test
    void estadoAntigoSemAsChavesNovasAbreEAceitaPatch() throws Exception {
        Mesa mesa = montarMesa();
        String ficha = criarFicha(mesa.jogador1(), mesa.campanhaId(), TipoFicha.PJ, "Ezra");
        // direto no banco, para as chaves faltarem de verdade (pela entidade seriam gravadas como null)
        assertThat(jdbcTemplate.update("update ficha set estado = ? format json where id = ?",
            "{\"atuais\": {\"PV\": 7}, \"abates\": {\"vampiros\": 3, \"outros\": 5000}}", UUID.fromString(ficha)))
            .isEqualTo(1);

        getFicha(mesa.jogador1(), mesa.campanhaId(), ficha)
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.estado.atuais.PV").value(7))
            .andExpect(jsonPath("$.estado.marca").doesNotExist())
            .andExpect(jsonPath("$.estado.papelCacador").doesNotExist())
            .andExpect(jsonPath("$.estado.abates.outros").value(5000));

        ops(mesa.jogador1(), mesa, ficha, """
            {"campo": "marca.nivel", "valor": 1}, {"campo": "abates.bruxos", "valor": 2}
            """).andExpect(status().isOk());

        getFicha(mesa.jogador1(), mesa.campanhaId(), ficha)
            .andExpect(jsonPath("$.estado.marca.nivel").value(1))
            .andExpect(jsonPath("$.estado.marca.runas", hasSize(0)))
            .andExpect(jsonPath("$.estado.marca.regeneracao").value(0))
            .andExpect(jsonPath("$.estado.abates.bruxos").value(2))
            .andExpect(jsonPath("$.estado.abates.vampiros").value(3))
            .andExpect(jsonPath("$.estado.abates.outros").value(5000));
    }

    // ---------- Validação ----------

    @ParameterizedTest(name = "[{index}] {0} = {1}")
    @CsvSource(delimiter = '|', textBlock = """
        marca.nivel         | 2
        marca.nivel         | -1
        marca.nivel         | "1"
        marca.nivel         | 0.5
        marca.nivel         | true
        marca.nivel         | null
        marca.regeneracao   | 11
        marca.regeneracao   | -1
        marca.regeneracao   | "5"
        marca.regeneracao   | 1.5
        marca.regeneracao   | true
        marca.regeneracao   | null
        abates.vampiros     | 1000
        abates.vampiros     | -1
        abates.bruxos       | 1000
        abates.bruxos       | -1
        abates.lobisomens   | 1000
        abates.lobisomens   | -1
        abates.outros       | 1000
        abates.outros       | -1
        abates.bruxos       | "1"
        abates.bruxos       | 1.5
        abates.bruxos       | true
        abates.bruxos       | null
        marca.runas         | [""]
        marca.runas         | ["   "]
        marca.runas         | ["Algiz", 3]
        marca.runas         | ["Algiz", null]
        marca.runas         | "Algiz"
        marca.runas         | null
        marca               | {"nivel": 1}
        marca               | 1
        marca.outra         | 1
        marca.runas.0       | "Algiz"
        papelCacador        | "LIDER"
        papelCacador        | "rastreador"
        papelCacador        | 1
        papelCacador        | true
        papelCacador.outro  | "MESTRE"
        """)
    void valorInvalidoRetorna400SemAlterarAFicha(String campo, String valorJson) throws Exception {
        Mesa mesa = montarMesa();
        String ficha = criarCacador(mesa.jogador1(), mesa, TipoFicha.PJ);

        op(mesa.jogador1(), mesa, ficha, campo, valorJson)
            .andExpect(status().isBadRequest())
            .andExpect(content().string(containsString("ops[0]")));

        conferirValoresIniciais(getFicha(mesa.jogador1(), mesa.campanhaId(), ficha));
    }

    @Test
    void runaAte40CaracteresSemContarOsEspacosDasPontas() throws Exception {
        Mesa mesa = montarMesa();
        String ficha = criarFicha(mesa.jogador1(), mesa.campanhaId(), TipoFicha.PJ, "Ezra");
        String noLimite = "a".repeat(FichaLimites.RUNA_MAXIMA);

        op(mesa.jogador1(), mesa, ficha, "marca.runas", "[\"" + noLimite + "a\"]").andExpect(status().isBadRequest());
        conferirValoresIniciais(getFicha(mesa.jogador1(), mesa.campanhaId(), ficha));

        op(mesa.jogador1(), mesa, ficha, "marca.runas", "[\"  " + noLimite + "  \"]")
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.estado.marca.runas", contains(noLimite)));
    }

    @Test
    void ate50Runas() throws Exception {
        Mesa mesa = montarMesa();
        String ficha = criarFicha(mesa.jogador1(), mesa.campanhaId(), TipoFicha.PJ, "Ezra");

        op(mesa.jogador1(), mesa, ficha, "marca.runas", listaDeRunas(FichaLimites.RUNAS_MAXIMAS + 1))
            .andExpect(status().isBadRequest());
        conferirValoresIniciais(getFicha(mesa.jogador1(), mesa.campanhaId(), ficha));

        op(mesa.jogador1(), mesa, ficha, "marca.runas", listaDeRunas(FichaLimites.RUNAS_MAXIMAS))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.estado.marca.runas", hasSize(FichaLimites.RUNAS_MAXIMAS)));
    }

    @Test
    void papelValidoEmOutraRacaRetorna400() throws Exception {
        Mesa mesa = montarMesa();
        String humano = criarFicha(mesa.jogador1(), mesa.campanhaId(), TipoFicha.PJ, "Ezra");

        op(mesa.jogador1(), mesa, humano, "papelCacador", "\"RASTREADOR\"")
            .andExpect(status().isBadRequest())
            .andExpect(content().string(containsString("O papel de Caçador só existe para a raça CACADOR.")));
        // fora da lista é 400 em qualquer raça
        op(mesa.jogador1(), mesa, humano, "papelCacador", "\"LIDER\"").andExpect(status().isBadRequest());

        conferirValoresIniciais(getFicha(mesa.jogador1(), mesa.campanhaId(), humano));
    }

    @ParameterizedTest(name = "[{index}] papelCacador = {0}")
    @ValueSource(strings = {"null", "\"\"", "\"   \""})
    void papelNuloOuVazioLimpaNoCacadorENaoMudaNadaEmOutraRaca(String vazio) throws Exception {
        Mesa mesa = montarMesa();
        String humano = criarFicha(mesa.jogador1(), mesa.campanhaId(), TipoFicha.PJ, "Lia");
        String cacador = criarCacador(mesa.jogador1(), mesa, TipoFicha.PJ);
        op(mesa.jogador1(), mesa, cacador, "papelCacador", "\"MESTRE\"").andExpect(status().isOk());

        op(mesa.jogador1(), mesa, humano, "papelCacador", vazio).andExpect(status().isOk());
        conferirValoresIniciais(getFicha(mesa.jogador1(), mesa.campanhaId(), humano));

        op(mesa.jogador1(), mesa, cacador, "papelCacador", vazio)
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.estado.papelCacador").doesNotExist());
    }

    @Test
    void opInvalidaNoMeioDosCamposNovosNaoAplicaNenhuma() throws Exception {
        Mesa mesa = montarMesa();
        String ficha = criarCacador(mesa.jogador1(), mesa, TipoFicha.PJ);

        ops(mesa.jogador1(), mesa, ficha, """
                {"campo": "papelCacador", "valor": "COMBATENTE"},
                {"campo": "marca.runas", "valor": ["Algiz"]},
                {"campo": "marca.nivel", "valor": 2},
                {"campo": "abates.lobisomens", "valor": 4}
                """)
            .andExpect(status().isBadRequest())
            .andExpect(content().string(containsString("ops[2]")));

        conferirValoresIniciais(getFicha(mesa.jogador1(), mesa.campanhaId(), ficha));
    }

    // ---------- Raça ----------

    @Test
    void papelDepoisDaTrocaParaCacadorPassaEAntesRetorna400() throws Exception {
        Mesa mesa = montarMesa();
        String ficha = criarFicha(mesa.jogador1(), mesa.campanhaId(), TipoFicha.PJ, "Ezra");

        ops(mesa.jogador1(), mesa, ficha, """
                {"campo": "papelCacador", "valor": "MESTRE"}, {"campo": "raca", "valor": "CACADOR"}
                """)
            .andExpect(status().isBadRequest())
            .andExpect(content().string(containsString("ops[0]")));
        getFicha(mesa.jogador1(), mesa.campanhaId(), ficha)
            .andExpect(jsonPath("$.raca").value("HUMANO"))
            .andExpect(jsonPath("$.estado.papelCacador").doesNotExist());

        ops(mesa.jogador1(), mesa, ficha, """
                {"campo": "raca", "valor": "CACADOR"}, {"campo": "papelCacador", "valor": "MESTRE"}
                """)
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.raca").value("CACADOR"))
            .andExpect(jsonPath("$.estado.papelCacador").value("MESTRE"));

        // CACADOR -> CACADOR não limpa o papel
        op(mesa.jogador1(), mesa, ficha, "raca", "\"CACADOR\"")
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.estado.papelCacador").value("MESTRE"));
    }

    @ParameterizedTest(name = "[{index}] CACADOR -> {0}")
    @ValueSource(strings = {"HUMANO", "BRUXO", "VAMPIRO", "LOBISOMEM", "VIAJANTE"})
    void trocarDeRacaLimpaSoOPapel(String raca) throws Exception {
        Mesa mesa = montarMesa();
        String ficha = criarCacador(mesa.jogador1(), mesa, TipoFicha.PJ);
        ops(mesa.jogador1(), mesa, ficha, OPS_DO_CONTRATO).andExpect(status().isOk());

        op(mesa.jogador1(), mesa, ficha, "raca", "\"" + raca + "\"").andExpect(status().isOk());

        getFicha(mesa.jogador1(), mesa.campanhaId(), ficha)
            .andExpect(jsonPath("$.raca").value(raca))
            .andExpect(jsonPath("$.estado.papelCacador").doesNotExist())
            .andExpect(jsonPath("$.estado.abates.vampiros").value(1))
            .andExpect(jsonPath("$.estado.marca.nivel").value(1))
            .andExpect(jsonPath("$.estado.marca.runas", contains("Ehwaz invertida")))
            .andExpect(jsonPath("$.estado.marca.regeneracao").value(10));
    }

    @Test
    void doisCacadoresPodemTerOMesmoPapelNaCampanha() throws Exception {
        Mesa mesa = montarMesa();
        String daAna = criarCacador(mesa.jogador1(), mesa, TipoFicha.PJ);
        String daBia = criarCacador(mesa.jogador2(), mesa, TipoFicha.PJ);

        op(mesa.jogador1(), mesa, daAna, "papelCacador", "\"MESTRE\"").andExpect(status().isOk());
        op(mesa.jogador2(), mesa, daBia, "papelCacador", "\"MESTRE\"").andExpect(status().isOk());

        getFicha(mesa.jogador1(), mesa.campanhaId(), daAna)
            .andExpect(jsonPath("$.estado.papelCacador").value("MESTRE"));
        getFicha(mesa.jogador2(), mesa.campanhaId(), daBia)
            .andExpect(jsonPath("$.estado.papelCacador").value("MESTRE"));
    }

    // ---------- Permissões ----------

    @Test
    void permissoesDosCamposDoCacador() throws Exception {
        Mesa mesa = montarMesa();
        String pj = criarCacador(mesa.jogador1(), mesa, TipoFicha.PJ);
        String npc = criarCacador(mesa.mestre(), mesa, TipoFicha.NPC);

        ops(mesa.mestre(), mesa, pj, OPS_DO_CONTRATO).andExpect(status().isForbidden());
        ops(mesa.jogador2(), mesa, pj, OPS_DO_CONTRATO).andExpect(status().isNotFound());
        ops(registrarELogar("Outro", "outro@email.com"), mesa, pj, OPS_DO_CONTRATO).andExpect(status().isNotFound());
        conferirValoresIniciais(getFicha(mesa.jogador1(), mesa.campanhaId(), pj));

        ops(mesa.mestre(), mesa, npc, OPS_DO_CONTRATO)
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.estado.papelCacador").value("RASTREADOR"));

        // papelCacador MESTRE é só um dado do personagem: a jogadora não passa a ver o NPC do Mestre
        op(mesa.jogador1(), mesa, pj, "papelCacador", "\"MESTRE\"").andExpect(status().isOk());
        getFicha(mesa.jogador1(), mesa.campanhaId(), npc).andExpect(status().isNotFound());
    }

    // ---------- Auxiliares ----------

    private String criarCacador(String token, Mesa mesa, TipoFicha tipo) throws Exception {
        String ficha = criarFicha(token, mesa.campanhaId(), tipo, "Caçador");
        op(token, mesa, ficha, "raca", "\"CACADOR\"").andExpect(status().isOk());
        return ficha;
    }

    private static void conferirValoresIniciais(ResultActions resposta) throws Exception {
        resposta.andExpect(status().isOk())
            .andExpect(jsonPath("$.estado.papelCacador").doesNotExist())
            .andExpect(jsonPath("$.estado.marca.nivel").value(0))
            .andExpect(jsonPath("$.estado.marca.runas", hasSize(0)))
            .andExpect(jsonPath("$.estado.marca.regeneracao").value(0))
            .andExpect(jsonPath("$.estado.abates.length()").value(4))
            .andExpect(jsonPath("$.estado.abates.vampiros").value(0))
            .andExpect(jsonPath("$.estado.abates.bruxos").value(0))
            .andExpect(jsonPath("$.estado.abates.lobisomens").value(0))
            .andExpect(jsonPath("$.estado.abates.outros").value(0));
    }

    private static String listaDeRunas(int quantidade) {
        return "[" + String.join(",", Collections.nCopies(quantidade, "\"Algiz\"")) + "]";
    }

    private ResultActions op(String token, Mesa mesa, String ficha, String campo, String valorJson) throws Exception {
        return ops(token, mesa, ficha, "{\"campo\": \"%s\", \"valor\": %s}".formatted(campo, valorJson));
    }

    private ResultActions ops(String token, Mesa mesa, String ficha, String ops) throws Exception {
        return patchFicha(token, mesa.campanhaId(), ficha, "{\"ops\": [" + ops + "]}");
    }
}
