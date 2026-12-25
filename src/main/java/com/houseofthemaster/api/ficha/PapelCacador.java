package com.houseofthemaster.api.ficha;

/**
 * Papel do personagem Caçador (estado.papelCacador), só para a raça CACADOR.
 *
 * NÃO é o participacao.Papel (MESTRE / JOGADOR), que controla permissão: este é só um dado do
 * personagem e não dá nem tira acesso de ninguém.
 */
public enum PapelCacador {
    MESTRE,
    RASTREADOR,
    COMBATENTE
}
