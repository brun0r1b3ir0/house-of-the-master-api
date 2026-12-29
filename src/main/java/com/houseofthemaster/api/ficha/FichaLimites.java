package com.houseofthemaster.api.ficha;

import java.util.List;

/**
 * Limites técnicos e valores aceitos da ficha (POST e PATCH). Único lugar a mudar.
 *
 * Não são regras de jogo: só tetos para impedir valores absurdos. As regras (ex.: atual <= máximo)
 * são do frontend. Campos com teto próprio do sistema (sangria 0-10) mantêm o seu.
 */
public final class FichaLimites {

    /** Teto dos inteiros da ficha sem teto próprio: atributos, atuais, contadores, ganho de perícia, condições etc. */
    public static final int VALOR_MAXIMO = 9999;

    /** Sangria tem teto próprio do sistema. */
    public static final int SANGRIA_MAXIMA = 10;

    /** Nome e ocupação da ficha. */
    public static final int TEXTO_MAXIMO = 120;

    /** Chave de condição (condicoes.<chave>). */
    public static final int CHAVE_CONDICAO_MAXIMA = 64;

    /** Caminho de uma op do PATCH (ex.: pericias.Armas de Fogo (Rifles/Espingardas).ganho). */
    public static final int CAMPO_OP_MAXIMO = 200;

    /** Operações por PATCH. */
    public static final int OPS_MAXIMAS = 100;

    /** regenOverrides.<PV|PE|PM>. */
    public static final int REGEN_OVERRIDE_MAXIMO = 99;

    /** abates.<vampiros|bruxos|lobisomens|outros>. */
    public static final int ABATES_MAXIMO = 999;

    /** marca.nivel. */
    public static final int MARCA_NIVEL_MAXIMO = 1;

    /** marca.regeneracao. */
    public static final int REGENERACAO_MAXIMA = 10;

    /** Caracteres de cada runa em marca.runas, sem os espaços das pontas. */
    public static final int RUNA_MAXIMA = 40;

    /** Itens em marca.runas (só um teto técnico). */
    public static final int RUNAS_MAXIMAS = 50;

    /** Itens em habilidades e em falhas, cada lista com a sua conta (só um teto técnico). */
    public static final int HABILIDADES_MAXIMAS = 50;

    /** Caracteres do nome de uma Habilidade ou Falha, sem os espaços das pontas. */
    public static final int HABILIDADE_NOME_MAXIMO = 80;

    /** Caracteres da descrição e do efeito de uma Habilidade ou Falha, cada um com a sua conta, sem os espaços das pontas. */
    public static final int HABILIDADE_TEXTO_MAXIMO = 2000;

    /** Valores aceitos em alcateia.papel. */
    public static final List<String> PAPEIS_ALCATEIA = List.of("membro", "alfa", "alfa-secundario");

    /** Valores aceitos em alcateia.linhagem. */
    public static final List<String> LINHAGENS_ALCATEIA = List.of("normal", "verdadeira");

    private FichaLimites() {
    }

    public static int maximoDoContador(String chave) {
        return "sangria".equals(chave) ? SANGRIA_MAXIMA : VALOR_MAXIMO;
    }
}
