package com.houseofthemaster.api.ficha;

import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.regex.Pattern;

/**
 * Valida e aplica as operações do PATCH de ficha (lista permitida da Etapa 4).
 *
 * Tetos técnicos em FichaLimites. Atômico em duas fases: validar() confere TODAS as ops sem tocar na ficha (qualquer op inválida
 * lança IllegalArgumentException = 400); só depois aplicar() escreve. Faixas validadas aqui são só as
 * básicas: "atual <= máximo" é responsabilidade do frontend (o máximo depende do cálculo).
 *
 * Fora da lista (400): valorInicial, ganhoTreino e qualquer campo não listado em MODELO-FICHA.md.
 * Em overrides e regenOverrides, valor null REMOVE a exceção (apaga a chave).
 * Em habilidades.<id> e falhas.<id>, valor objeto adiciona ou substitui o item inteiro, e null o remove.
 */
@Component
public class FichaPatchAplicador {

    static final Pattern CHAVE_CONDICAO = Pattern.compile("^[a-z0-9]+(-[a-z0-9]+)*$");

    /** Id de Habilidade ou Falha: UUID 8-4-4-4-12, só minúsculas. */
    static final Pattern ID_ITEM = Pattern.compile("^[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}$");

    private static final List<String> CAMPOS_HABILIDADE =
        List.of("id", "nome", "grau", "passiva", "base", "descricao", "efeito");
    private static final List<String> CAMPOS_FALHA = List.of("id", "nome", "grau", "descricao", "efeito");
    private static final List<String> CAMPOS_BASE = List.of("tipo", "nome");
    private static final List<String> GRAUS_HABILIDADE =
        Arrays.stream(GrauHabilidade.values()).map(Enum::name).toList();
    private static final List<String> GRAUS_FALHA =
        GRAUS_HABILIDADE.stream().filter(grau -> !GrauHabilidade.UNICO.name().equals(grau)).toList();

    private static final String PAPEL_CACADOR = "papelCacador";
    private static final String PREFIXO_PERICIAS = "pericias.";
    private static final String SUFIXO_GANHO = ".ganho";

    /**
     * Onde uma op lê e escreve na ficha. Valores no formato do log: Integer, String, Boolean, List<String>,
     * Map (item de habilidades ou falhas) ou null. Nunca uma classe do estado: a junção do log compara o
     * valor em memória com o lido do banco, que volta como JSON simples.
     */
    interface Alvo {
        Object ler(Ficha ficha);

        void escrever(Ficha ficha, Object valor);
    }

    /** Op já validada, pronta para aplicar. */
    record Alteracao(String campo, Alvo alvo, Object novo) {
    }

    /** Op que de fato mudou a ficha (valor novo diferente do anterior). */
    public record AlteracaoAplicada(String campo, Object anterior, Object novo) {
    }

    // ---------- Fase 1: validar tudo, sem alterar nada ----------

    /**
     * As ops são avaliadas NA ORDEM, com a raça "corrente" do PATCH: raca -> LOBISOMEM seguida de
     * pericias.Olfato.ganho passa. Trocar a raça para outra que não LOBISOMEM acrescenta, logo após a op
     * de raça, a zeragem de ganho e ganhoTreino de Olfato (registrada no log como qualquer alteração).
     * raca null, "" ou só espaços vale como HUMANO. VAMPIRO é permanente: sair dele (inclusive para
     * null/"") é 400. Entrar nele (transformação) acrescenta, logo após a op de raça, atributos.FOR = 120 e atributos.DES = 120. Com a raça corrente VAMPIRO,
     * atributos.FOR e atributos.DES só aceitam 120 (no-op); outro valor é 400.
     * papelCacador só aceita um papel com a raça corrente CACADOR (null ou vazio passa em qualquer raça).
     * Trocar CACADOR por outra raça acrescenta, logo após a op de raça, papelCacador = null; marca e
     * abates não mudam.
     * habilidades.<id> e falhas.<id>: o teto de itens também segue a ordem das ops, com os ids "correntes"
     * de cada lista (remover e depois adicionar passa com a lista cheia; o contrário é 400). Só formato: EH,
     * PE, valor mínimo da base e exclusividade do grau UNICO não são conferidos. Trocar de raça não altera
     * nenhuma das duas listas.
     */
    public List<Alteracao> validar(Ficha ficha, List<OpPatch> ops) {
        List<Alteracao> alteracoes = new ArrayList<>();
        Raca racaCorrente = ficha.getRaca();
        Set<String> idsHabilidades = idsAtuais(ficha, LISTA_HABILIDADES);
        Set<String> idsFalhas = idsAtuais(ficha, LISTA_FALHAS);
        for (int i = 0; i < ops.size(); i++) {
            OpPatch op = ops.get(i);
            Alteracao alteracao;
            try {
                alteracao = validar(ficha, op, racaCorrente, idsHabilidades, idsFalhas);
            } catch (IllegalArgumentException e) {
                throw new IllegalArgumentException("ops[" + i + "] (" + op.getCampo() + "): " + e.getMessage());
            }
            if (!"raca".equals(alteracao.campo())) {
                alteracoes.add(alteracao);
                continue;
            }

            Raca nova = Raca.valueOf((String) alteracao.novo());
            if (!RegrasRaca.trocaPermitida(racaCorrente, nova)) {
                throw new IllegalArgumentException(
                    "ops[" + i + "] (" + op.getCampo() + "): " + RegrasRaca.MENSAGEM_VAMPIRO_PERMANENTE);
            }
            alteracoes.add(alteracao);
            if (nova != racaCorrente && nova != Raca.LOBISOMEM) {
                alteracoes.addAll(zerarOlfato(ficha));
            }
            if (racaCorrente == Raca.CACADOR && nova != Raca.CACADOR) {
                alteracoes.add(new Alteracao(PAPEL_CACADOR, alvoPapelCacador(), null));
            }
            if (RegrasRaca.transformaEmVampiro(racaCorrente, nova)) {
                alteracoes.addAll(transformarEmVampiro());
            }
            racaCorrente = nova;
        }
        return alteracoes;
    }

    /** Na transformação em Vampiro, FOR e DES passam a 120 (em estado.atributos, com eventos no log). */
    private static List<Alteracao> transformarEmVampiro() {
        return FichaEstado.ATRIBUTOS.stream()
            .filter(RegrasRaca.ATRIBUTOS_FIXOS_VAMPIRO::containsKey)
            .map(chave -> new Alteracao("atributos." + chave,
                alvoMapa(FichaEstado::getAtributos, FichaEstado::setAtributos, chave),
                RegrasRaca.ATRIBUTOS_FIXOS_VAMPIRO.get(chave)))
            .toList();
    }

    /** Ao deixar de ser Lobisomem, Olfato volta a 0 (ganho e ganhoTreino). */
    private static List<Alteracao> zerarOlfato(Ficha ficha) {
        return ficha.getPericias().stream()
            .filter(p -> RegrasPericia.OLFATO.equals(p.getNome()))
            .findFirst()
            .map(olfato -> List.of(
                new Alteracao(PREFIXO_PERICIAS + RegrasPericia.OLFATO + SUFIXO_GANHO,
                    alvo(f -> olfato.getGanho(), (f, v) -> olfato.setGanho((Integer) v)), 0),
                new Alteracao(PREFIXO_PERICIAS + RegrasPericia.OLFATO + ".ganhoTreino",
                    alvo(f -> olfato.getGanhoTreino(), (f, v) -> olfato.setGanhoTreino((Integer) v)), 0)))
            .orElse(List.of());
    }

    private Alteracao validar(Ficha ficha, OpPatch op, Raca racaCorrente,
                              Set<String> idsHabilidades, Set<String> idsFalhas) {
        String campo = op.getCampo();
        JsonNode valor = op.getValor();
        if (valor == null) {
            throw new IllegalArgumentException("valor é obrigatório.");
        }

        switch (campo) {
            case "nome":
                return new Alteracao(campo,
                    alvo(Ficha::getNome, (f, v) -> f.setNome((String) v)),
                    texto(valor, false));
            case "ocupacao":
                return new Alteracao(campo,
                    alvo(Ficha::getOcupacao, (f, v) -> f.setOcupacao((String) v)),
                    texto(valor, true));
            case "raca":
                // Não existe ficha sem raça: null, "" ou só espaços valem como HUMANO.
                return new Alteracao(campo,
                    alvo(f -> nomeOuNull(f.getRaca()), (f, v) -> f.setRaca(Raca.valueOf((String) v))),
                    valor.isNull() || (valor.isString() && valor.stringValue().isBlank())
                        ? Raca.HUMANO.name()
                        : enumeracao(valor, Raca.class, false));
            case "estagioSanidade":
                return new Alteracao(campo,
                    alvoEstado(e -> nomeOuNull(e.getEstagioSanidade()),
                        (e, v) -> e.setEstagioSanidade(EstagioSanidade.valueOf((String) v))),
                    enumeracao(valor, EstagioSanidade.class, false));
            case PAPEL_CACADOR:
                return new Alteracao(campo, alvoPapelCacador(), papelCacador(valor, racaCorrente));
            case "perdaPermanenteTam":
                return new Alteracao(campo,
                    alvoEstado(FichaEstado::getPerdaPermanenteTam, (e, v) -> e.setPerdaPermanenteTam((Integer) v)),
                    inteiro(valor, FichaLimites.VALOR_MAXIMO));
            default:
                break;
        }

        int ponto = campo.indexOf('.');
        String grupo = ponto < 0 ? campo : campo.substring(0, ponto);
        String chave = ponto < 0 ? "" : campo.substring(ponto + 1);

        return switch (grupo) {
            case "atributos" -> validarAtributo(campo, chave, valor, racaCorrente);
            case "atuais" -> new Alteracao(campo,
                alvoMapa(FichaEstado::getAtuais, FichaEstado::setAtuais, chaveConhecida(chave, FichaEstado.ATUAIS)),
                inteiro(valor, FichaLimites.VALOR_MAXIMO));
            case "contadores" -> new Alteracao(campo,
                alvoMapa(FichaEstado::getContadores, FichaEstado::setContadores, chaveConhecida(chave, FichaEstado.CONTADORES)),
                inteiro(valor, FichaLimites.maximoDoContador(chave)));
            case "flags" -> new Alteracao(campo,
                alvoMapa(FichaEstado::getFlags, FichaEstado::setFlags, chaveConhecida(chave, FichaEstado.FLAGS)),
                booleano(valor));
            case "condicoes" -> new Alteracao(campo,
                alvoMapa(FichaEstado::getCondicoes, FichaEstado::setCondicoes, chaveDeCondicao(chave)),
                inteiro(valor, FichaLimites.VALOR_MAXIMO));
            case "abates" -> new Alteracao(campo,
                alvoMapa(FichaEstado::getAbates, FichaEstado::setAbates, chaveConhecida(chave, FichaEstado.ABATES)),
                inteiro(valor, FichaLimites.ABATES_MAXIMO));
            case "overrides" -> new Alteracao(campo,
                alvoMapaRemovivel(FichaEstado::getOverrides, FichaEstado::setOverrides,
                    chaveConhecida(chave, FichaEstado.OVERRIDES)),
                inteiroOuNulo(valor, FichaLimites.VALOR_MAXIMO));
            case "regenOverrides" -> new Alteracao(campo,
                alvoMapaRemovivel(FichaEstado::getRegenOverrides, FichaEstado::setRegenOverrides,
                    chaveConhecida(chave, FichaEstado.REGEN_OVERRIDES)),
                inteiroOuNulo(valor, FichaLimites.REGEN_OVERRIDE_MAXIMO));
            case "alcateia" -> validarAlcateia(campo, chave, valor);
            case "marca" -> validarMarca(campo, chave, valor);
            case "pericias" -> validarPericia(ficha, campo, valor, racaCorrente);
            case "habilidades" -> validarItem(campo, chave, valor, LISTA_HABILIDADES, idsHabilidades,
                () -> habilidade(ficha, chave, valor));
            case "falhas" -> validarItem(campo, chave, valor, LISTA_FALHAS, idsFalhas,
                () -> falha(chave, valor));
            default -> throw naoPermitido();
        };
    }

    /** FOR/DES de Vampiro (raça corrente do PATCH) são fixas: só 120 é aceito, e não muda nada. */
    private static Alteracao validarAtributo(String campo, String chave, JsonNode valor, Raca racaCorrente) {
        chaveConhecida(chave, FichaEstado.ATRIBUTOS);
        Integer numero = inteiro(valor, FichaLimites.VALOR_MAXIMO);
        Integer fixo = RegrasRaca.atributoFixo(racaCorrente, chave);
        if (fixo != null && !fixo.equals(numero)) {
            throw new IllegalArgumentException(RegrasRaca.MENSAGEM_FOR_DES_VAMPIRO);
        }
        return new Alteracao(campo, alvoMapa(FichaEstado::getAtributos, FichaEstado::setAtributos, chave), numero);
    }

    private static Alteracao validarAlcateia(String campo, String chave, JsonNode valor) {
        return switch (chave) {
            case "ativa" -> new Alteracao(campo,
                alvoAlcateia(FichaEstado.Alcateia::isAtiva, (a, v) -> a.setAtiva((Boolean) v)),
                booleano(valor));
            case "membros" -> new Alteracao(campo,
                alvoAlcateia(FichaEstado.Alcateia::getMembros, (a, v) -> a.setMembros((Integer) v)),
                inteiro(valor, FichaLimites.VALOR_MAXIMO));
            case "papel" -> new Alteracao(campo,
                alvoAlcateia(FichaEstado.Alcateia::getPapel, (a, v) -> a.setPapel((String) v)),
                opcao(valor, FichaLimites.PAPEIS_ALCATEIA));
            case "linhagem" -> new Alteracao(campo,
                alvoAlcateia(FichaEstado.Alcateia::getLinhagem, (a, v) -> a.setLinhagem((String) v)),
                opcao(valor, FichaLimites.LINHAGENS_ALCATEIA));
            default -> throw naoPermitido();
        };
    }

    /** A Marca vale em qualquer raça. runas é sempre a lista inteira (substitui a anterior). */
    private static Alteracao validarMarca(String campo, String chave, JsonNode valor) {
        return switch (chave) {
            case "nivel" -> new Alteracao(campo,
                alvoMarca(FichaEstado.Marca::getNivel, (m, v) -> m.setNivel((Integer) v)),
                inteiro(valor, FichaLimites.MARCA_NIVEL_MAXIMO));
            case "runas" -> new Alteracao(campo, alvoRunas(), runas(valor));
            case "regeneracao" -> new Alteracao(campo,
                alvoMarca(FichaEstado.Marca::getRegeneracao, (m, v) -> m.setRegeneracao((Integer) v)),
                inteiro(valor, FichaLimites.REGENERACAO_MAXIMA));
            default -> throw naoPermitido();
        };
    }

    /**
     * Só pericias.<nome>.ganho é permitido; o nome pode conter espaços, parênteses e barras.
     * Olfato só para LOBISOMEM (raça corrente do PATCH).
     */
    private Alteracao validarPericia(Ficha ficha, String campo, JsonNode valor, Raca racaCorrente) {
        if (!campo.startsWith(PREFIXO_PERICIAS) || !campo.endsWith(SUFIXO_GANHO)
                || campo.length() <= PREFIXO_PERICIAS.length() + SUFIXO_GANHO.length()) {
            throw naoPermitido();
        }
        String nome = campo.substring(PREFIXO_PERICIAS.length(), campo.length() - SUFIXO_GANHO.length());
        if (!RegrasPericia.permitidaParaRaca(nome, racaCorrente)) {
            throw new IllegalArgumentException(RegrasPericia.MENSAGEM_OLFATO);
        }

        FichaPericia pericia = ficha.getPericias().stream()
            .filter(p -> p.getNome().equals(nome))
            .findFirst()
            .orElseThrow(() -> new IllegalArgumentException("a ficha não tem a perícia \"" + nome + "\"."));

        return new Alteracao(campo,
            alvo(f -> pericia.getGanho(), (f, v) -> pericia.setGanho((Integer) v)),
            inteiro(valor, FichaLimites.VALOR_MAXIMO));
    }

    /**
     * Item de habilidades ou falhas: null remove (sem erro se não existir); objeto adiciona ou substitui.
     * idsCorrentes são os ids da lista depois das ops anteriores do mesmo PATCH, e é atualizado aqui.
     */
    private static Alteracao validarItem(String campo, String id, JsonNode valor, ListaDeItens<?> lista,
                                         Set<String> idsCorrentes, Supplier<Map<String, Object>> lerItem) {
        if (!ID_ITEM.matcher(id).matches()) {
            throw new IllegalArgumentException(
                "use " + lista.nome() + ".<id>, com o id em formato UUID e só letras minúsculas.");
        }
        if (valor.isNull()) {
            idsCorrentes.remove(id);
            return new Alteracao(campo, alvoItem(lista, id), null);
        }
        Map<String, Object> item = lerItem.get();
        if (!idsCorrentes.contains(id) && idsCorrentes.size() >= FichaLimites.HABILIDADES_MAXIMAS) {
            throw new IllegalArgumentException(
                lista.nome() + " deve ter no máximo " + FichaLimites.HABILIDADES_MAXIMAS + " itens.");
        }
        idsCorrentes.add(id);
        return new Alteracao(campo, alvoItem(lista, id), item);
    }

    // ---------- Fase 2: aplicar ----------

    /**
     * Aplica as alterações já validadas, em ordem, e devolve o saldo por campo: do valor original ao
     * final. Ops repetidas no mesmo campo viram uma alteração só; campo que termina igual ao original
     * não aparece (nem gera evento, nem avança atualizadaEm).
     */
    public List<AlteracaoAplicada> aplicar(Ficha ficha, List<Alteracao> alteracoes) {
        Map<String, Object> originais = new LinkedHashMap<>();
        Map<String, Object> finais = new LinkedHashMap<>();
        for (Alteracao alteracao : alteracoes) {
            Object atual = alteracao.alvo().ler(ficha);
            // containsKey, e não putIfAbsent: este trata original null como ausente e o sobrescreveria.
            if (!originais.containsKey(alteracao.campo())) {
                originais.put(alteracao.campo(), atual);
            }
            if (!Objects.equals(atual, alteracao.novo())) {
                alteracao.alvo().escrever(ficha, alteracao.novo());
            }
            finais.put(alteracao.campo(), alteracao.novo());
        }

        List<AlteracaoAplicada> saldo = new ArrayList<>();
        originais.forEach((campo, original) -> {
            Object fim = finais.get(campo);
            if (!Objects.equals(original, fim)) {
                saldo.add(new AlteracaoAplicada(campo, original, fim));
            }
        });
        return saldo;
    }

    // ---------- Valores ----------

    private static Integer inteiro(JsonNode valor, int maximo) {
        if (!valor.isIntegralNumber() || !valor.canConvertToInt()) {
            throw new IllegalArgumentException("deve ser um número inteiro.");
        }
        int numero = valor.intValue();
        if (numero < 0 || numero > maximo) {
            throw new IllegalArgumentException("deve estar entre 0 e " + maximo + ".");
        }
        return numero;
    }

    /** Inteiro na faixa, ou null (usado para remover uma exceção). */
    private static Integer inteiroOuNulo(JsonNode valor, int maximo) {
        if (valor.isNull()) {
            return null;
        }
        try {
            return inteiro(valor, maximo);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException(e.getMessage() + " Use null para remover a exceção.");
        }
    }

    private static String opcao(JsonNode valor, List<String> permitidas) {
        if (!valor.isString() || !permitidas.contains(valor.stringValue())) {
            throw new IllegalArgumentException("deve ser um de " + permitidas + ".");
        }
        return valor.stringValue();
    }

    /** null, "" ou só espaços = sem papel, em qualquer raça; um papel só com a raça corrente CACADOR. */
    private static String papelCacador(JsonNode valor, Raca racaCorrente) {
        if (valor.isNull() || (valor.isString() && valor.stringValue().isBlank())) {
            return null;
        }
        String papel = enumeracao(valor, PapelCacador.class, true);
        if (racaCorrente != Raca.CACADOR) {
            throw new IllegalArgumentException(RegrasRaca.MENSAGEM_PAPEL_CACADOR);
        }
        return papel;
    }

    /** Lista nova e imutável com os textos sem espaços nas pontas, na ordem enviada. */
    private static List<String> runas(JsonNode valor) {
        if (!valor.isArray()) {
            throw new IllegalArgumentException("deve ser uma lista de textos.");
        }
        if (valor.size() > FichaLimites.RUNAS_MAXIMAS) {
            throw new IllegalArgumentException("deve ter no máximo " + FichaLimites.RUNAS_MAXIMAS + " runas.");
        }
        List<String> runas = new ArrayList<>();
        for (JsonNode item : valor) {
            if (!item.isString()) {
                throw new IllegalArgumentException("cada runa deve ser um texto.");
            }
            String runa = item.stringValue().strip();
            if (runa.isEmpty()) {
                throw new IllegalArgumentException("uma runa não pode ficar em branco.");
            }
            if (runa.length() > FichaLimites.RUNA_MAXIMA) {
                throw new IllegalArgumentException(
                    "cada runa deve ter no máximo " + FichaLimites.RUNA_MAXIMA + " caracteres.");
            }
            runas.add(runa);
        }
        return List.copyOf(runas);
    }

    private static Map<String, Object> habilidade(Ficha ficha, String id, JsonNode valor) {
        conferirItem(id, valor, CAMPOS_HABILIDADE);
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("id", id);
        item.put("nome", campoDoItem("nome", () -> nomeDeItem(valor.get("nome"))));
        item.put("grau", campoDoItem("grau", () -> opcao(obrigatorio(valor.get("grau")), GRAUS_HABILIDADE)));
        item.put("passiva", campoDoItem("passiva", () -> booleano(obrigatorio(valor.get("passiva")))));
        item.put("base", campoDoItem("base", () -> base(ficha, obrigatorio(valor.get("base")))));
        item.put("descricao", campoDoItem("descricao", () -> textoDeItem(valor.get("descricao"))));
        item.put("efeito", campoDoItem("efeito", () -> textoDeItem(valor.get("efeito"))));
        return item;
    }

    private static Map<String, Object> falha(String id, JsonNode valor) {
        conferirItem(id, valor, CAMPOS_FALHA);
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("id", id);
        item.put("nome", campoDoItem("nome", () -> nomeDeItem(valor.get("nome"))));
        item.put("grau", campoDoItem("grau", () -> opcao(obrigatorio(valor.get("grau")), GRAUS_FALHA)));
        item.put("descricao", campoDoItem("descricao", () -> textoDeItem(valor.get("descricao"))));
        item.put("efeito", campoDoItem("efeito", () -> textoDeItem(valor.get("efeito"))));
        return item;
    }

    /** O valor é um objeto só com os campos permitidos; o id é opcional, mas tem de ser o do caminho. */
    private static void conferirItem(String id, JsonNode valor, List<String> permitidos) {
        if (!valor.isObject()) {
            throw new IllegalArgumentException("deve ser um objeto, ou null para remover.");
        }
        conferirCampos(valor, permitidos);
        JsonNode idDoCorpo = valor.get("id");
        if (idDoCorpo != null && !(idDoCorpo.isString() && id.equals(idDoCorpo.stringValue()))) {
            throw new IllegalArgumentException("id deve ser igual ao do caminho.");
        }
    }

    private static void conferirCampos(JsonNode objeto, List<String> permitidos) {
        if (!permitidos.containsAll(objeto.propertyNames())) {
            throw new IllegalArgumentException("só aceita os campos " + permitidos + ".");
        }
    }

    /** Perícia: qualquer uma que exista na ficha, sem restrição de raça (nem no Olfato). */
    private static Map<String, Object> base(Ficha ficha, JsonNode valor) {
        if (!valor.isObject()) {
            throw new IllegalArgumentException("deve ser um objeto com tipo e nome.");
        }
        conferirCampos(valor, CAMPOS_BASE);
        String tipo = campoDoItem("tipo",
            () -> enumeracao(obrigatorio(valor.get("tipo")), TipoBaseHabilidade.class, false));
        String nome = campoDoItem("nome", () -> {
            JsonNode texto = obrigatorio(valor.get("nome"));
            if (TipoBaseHabilidade.valueOf(tipo) == TipoBaseHabilidade.ATRIBUTO) {
                return opcao(texto, FichaEstado.ATRIBUTOS);
            }
            if (!texto.isString()
                    || ficha.getPericias().stream().noneMatch(p -> p.getNome().equals(texto.stringValue()))) {
                throw new IllegalArgumentException("deve ser o nome de uma perícia da ficha.");
            }
            return texto.stringValue();
        });

        Map<String, Object> base = new LinkedHashMap<>();
        base.put("tipo", tipo);
        base.put("nome", nome);
        return base;
    }

    private static String nomeDeItem(JsonNode valor) {
        String nome = textoSemPontas(obrigatorio(valor), FichaLimites.HABILIDADE_NOME_MAXIMO);
        if (nome.isEmpty()) {
            throw new IllegalArgumentException("não pode ficar em branco.");
        }
        return nome;
    }

    /** Descrição ou efeito: ausente ou null grava "". */
    private static String textoDeItem(JsonNode valor) {
        return valor == null || valor.isNull()
            ? ""
            : textoSemPontas(valor, FichaLimites.HABILIDADE_TEXTO_MAXIMO);
    }

    /** Texto sem os espaços das pontas. O caractere nulo é recusado: o jsonb do Postgres não o aceita. */
    private static String textoSemPontas(JsonNode valor, int maximo) {
        if (!valor.isString()) {
            throw new IllegalArgumentException("deve ser um texto.");
        }
        String texto = valor.stringValue().strip();
        if (texto.indexOf('\0') >= 0) {
            throw new IllegalArgumentException("não pode ter o caractere nulo.");
        }
        if (texto.length() > maximo) {
            throw new IllegalArgumentException("deve ter no máximo " + maximo + " caracteres.");
        }
        return texto;
    }

    private static JsonNode obrigatorio(JsonNode valor) {
        if (valor == null) {
            throw new IllegalArgumentException("é obrigatório.");
        }
        return valor;
    }

    /** Lê um campo de dentro do item e põe o nome dele na frente da mensagem de erro. */
    private static <T> T campoDoItem(String nome, Supplier<T> ler) {
        try {
            return ler.get();
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException(nome + ": " + e.getMessage());
        }
    }

    private static Boolean booleano(JsonNode valor) {
        if (!valor.isBoolean()) {
            throw new IllegalArgumentException("deve ser true ou false.");
        }
        return valor.booleanValue();
    }

    private static String texto(JsonNode valor, boolean aceitaNulo) {
        if (valor.isNull() && aceitaNulo) {
            return null;
        }
        if (!valor.isString()) {
            throw new IllegalArgumentException(aceitaNulo ? "deve ser um texto ou null." : "deve ser um texto.");
        }
        String texto = valor.stringValue();
        if (!aceitaNulo && texto.isBlank()) {
            throw new IllegalArgumentException("não pode ficar em branco.");
        }
        if (texto.length() > FichaLimites.TEXTO_MAXIMO) {
            throw new IllegalArgumentException("deve ter no máximo " + FichaLimites.TEXTO_MAXIMO + " caracteres.");
        }
        return texto;
    }

    private static <E extends Enum<E>> String enumeracao(JsonNode valor, Class<E> tipo, boolean aceitaNulo) {
        if (valor.isNull() && aceitaNulo) {
            return null;
        }
        String permitidos = Arrays.toString(tipo.getEnumConstants());
        if (!valor.isString()) {
            throw new IllegalArgumentException("deve ser um de " + permitidos + (aceitaNulo ? " ou null." : "."));
        }
        try {
            return Enum.valueOf(tipo, valor.stringValue()).name();
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("deve ser um de " + permitidos + (aceitaNulo ? " ou null." : "."));
        }
    }

    // ---------- Chaves ----------

    private static String chaveConhecida(String chave, List<String> permitidas) {
        if (!permitidas.contains(chave)) {
            throw naoPermitido();
        }
        return chave;
    }

    private static String chaveDeCondicao(String chave) {
        if (chave.length() > FichaLimites.CHAVE_CONDICAO_MAXIMA || !CHAVE_CONDICAO.matcher(chave).matches()) {
            throw new IllegalArgumentException("chave de condição inválida: use letras minúsculas, números e hífens"
                + " (ex.: em-choque), com até " + FichaLimites.CHAVE_CONDICAO_MAXIMA + " caracteres.");
        }
        return chave;
    }

    private static IllegalArgumentException naoPermitido() {
        return new IllegalArgumentException("campo não permitido.");
    }

    // ---------- Alvos ----------

    private static Alvo alvo(Function<Ficha, Object> ler, BiConsumer<Ficha, Object> escrever) {
        return new Alvo() {
            @Override
            public Object ler(Ficha ficha) {
                return ler.apply(ficha);
            }

            @Override
            public void escrever(Ficha ficha, Object valor) {
                escrever.accept(ficha, valor);
            }
        };
    }

    private static Alvo alvoEstado(Function<FichaEstado, Object> ler, BiConsumer<FichaEstado, Object> escrever) {
        return alvo(f -> ler.apply(f.getEstado()), (f, v) -> escrever.accept(f.getEstado(), v));
    }

    @SuppressWarnings("unchecked")
    private static <T> Alvo alvoMapa(Function<FichaEstado, Map<String, T>> mapa,
                                     BiConsumer<FichaEstado, Map<String, T>> definirMapa,
                                     String chave) {
        return alvoEstado(
            e -> mapa.apply(e) == null ? null : mapa.apply(e).get(chave),
            (e, v) -> {
                if (mapa.apply(e) == null) {
                    definirMapa.accept(e, new LinkedHashMap<>());
                }
                mapa.apply(e).put(chave, (T) v);
            });
    }

    /** Como alvoMapa, mas escrever null apaga a chave (remove a exceção) em vez de gravar null. */
    private static Alvo alvoMapaRemovivel(Function<FichaEstado, Map<String, Object>> mapa,
                                          BiConsumer<FichaEstado, Map<String, Object>> definirMapa,
                                          String chave) {
        return alvoEstado(
            e -> mapa.apply(e) == null ? null : mapa.apply(e).get(chave),
            (e, v) -> {
                if (v == null) {
                    if (mapa.apply(e) != null) {
                        mapa.apply(e).remove(chave);
                    }
                    return;
                }
                if (mapa.apply(e) == null) {
                    definirMapa.accept(e, new LinkedHashMap<>());
                }
                mapa.apply(e).put(chave, v);
            });
    }

    /** Campo da alcateia; se a ficha não tiver alcateia, ela é criada com os valores iniciais. */
    private static Alvo alvoAlcateia(Function<FichaEstado.Alcateia, Object> ler,
                                     BiConsumer<FichaEstado.Alcateia, Object> escrever) {
        return alvoEstado(
            e -> e.getAlcateia() == null ? null : ler.apply(e.getAlcateia()),
            (e, v) -> {
                if (e.getAlcateia() == null) {
                    e.setAlcateia(FichaDefaults.alcateiaInicial());
                }
                escrever.accept(e.getAlcateia(), v);
            });
    }

    /** Campo da marca; se a ficha não tiver marca, ela é criada com os valores iniciais. */
    private static Alvo alvoMarca(Function<FichaEstado.Marca, Object> ler,
                                  BiConsumer<FichaEstado.Marca, Object> escrever) {
        return alvoEstado(
            e -> e.getMarca() == null ? null : ler.apply(e.getMarca()),
            (e, v) -> {
                if (e.getMarca() == null) {
                    e.setMarca(FichaDefaults.marcaInicial());
                }
                escrever.accept(e.getMarca(), v);
            });
    }

    @SuppressWarnings("unchecked")
    private static Alvo alvoRunas() {
        return alvoMarca(FichaEstado.Marca::getRunas, (m, v) -> m.setRunas((List<String>) v));
    }

    /** Uma lista do estado com itens por id, e a conversão entre o item e o Map gravado no log. */
    private record ListaDeItens<T>(String nome,
                                   Function<FichaEstado, List<T>> ler,
                                   BiConsumer<FichaEstado, List<T>> definir,
                                   Function<T, String> id,
                                   Function<T, Map<String, Object>> paraMapa,
                                   Function<Map<String, Object>, T> deMapa) {

        /** Lista null (estado antigo) vale como vazia. */
        List<T> itens(FichaEstado estado) {
            List<T> itens = ler.apply(estado);
            return itens == null ? List.of() : itens;
        }
    }

    private static final ListaDeItens<FichaEstado.Habilidade> LISTA_HABILIDADES = new ListaDeItens<>("habilidades",
        FichaEstado::getHabilidades, FichaEstado::setHabilidades, FichaEstado.Habilidade::getId,
        FichaPatchAplicador::mapaDaHabilidade, FichaPatchAplicador::habilidadeDoMapa);

    private static final ListaDeItens<FichaEstado.Falha> LISTA_FALHAS = new ListaDeItens<>("falhas",
        FichaEstado::getFalhas, FichaEstado::setFalhas, FichaEstado.Falha::getId,
        FichaPatchAplicador::mapaDaFalha, FichaPatchAplicador::falhaDoMapa);

    private static <T> Set<String> idsAtuais(Ficha ficha, ListaDeItens<T> lista) {
        Set<String> ids = new HashSet<>();
        lista.itens(ficha.getEstado()).forEach(item -> ids.add(lista.id().apply(item)));
        return ids;
    }

    /** Um item da lista: null remove, id novo vai para o fim, id existente é trocado na mesma posição. */
    @SuppressWarnings("unchecked")
    private static <T> Alvo alvoItem(ListaDeItens<T> lista, String id) {
        return alvoEstado(
            e -> lista.itens(e).stream()
                .filter(item -> id.equals(lista.id().apply(item)))
                .findFirst()
                .map(lista.paraMapa())
                .orElse(null),
            (e, v) -> {
                List<T> nova = new ArrayList<>(lista.itens(e));
                if (v == null) {
                    nova.removeIf(item -> id.equals(lista.id().apply(item)));
                } else {
                    T item = lista.deMapa().apply((Map<String, Object>) v);
                    int posicao = nova.stream().map(lista.id()).toList().indexOf(id);
                    if (posicao < 0) {
                        nova.add(item);
                    } else {
                        nova.set(posicao, item);
                    }
                }
                lista.definir().accept(e, nova);
            });
    }

    // Os Maps abaixo têm as mesmas chaves e tipos que o JSON do log devolve ao ser lido do banco.

    private static Map<String, Object> mapaDaHabilidade(FichaEstado.Habilidade habilidade) {
        Map<String, Object> base = new LinkedHashMap<>();
        base.put("tipo", nomeOuNull(habilidade.getBase().getTipo()));
        base.put("nome", habilidade.getBase().getNome());

        Map<String, Object> mapa = new LinkedHashMap<>();
        mapa.put("id", habilidade.getId());
        mapa.put("nome", habilidade.getNome());
        mapa.put("grau", nomeOuNull(habilidade.getGrau()));
        mapa.put("passiva", habilidade.isPassiva());
        mapa.put("base", base);
        mapa.put("descricao", habilidade.getDescricao());
        mapa.put("efeito", habilidade.getEfeito());
        return mapa;
    }

    @SuppressWarnings("unchecked")
    private static FichaEstado.Habilidade habilidadeDoMapa(Map<String, Object> mapa) {
        Map<String, Object> mapaDaBase = (Map<String, Object>) mapa.get("base");
        FichaEstado.BaseHabilidade base = new FichaEstado.BaseHabilidade();
        base.setTipo(TipoBaseHabilidade.valueOf((String) mapaDaBase.get("tipo")));
        base.setNome((String) mapaDaBase.get("nome"));

        FichaEstado.Habilidade habilidade = new FichaEstado.Habilidade();
        habilidade.setId((String) mapa.get("id"));
        habilidade.setNome((String) mapa.get("nome"));
        habilidade.setGrau(GrauHabilidade.valueOf((String) mapa.get("grau")));
        habilidade.setPassiva((Boolean) mapa.get("passiva"));
        habilidade.setBase(base);
        habilidade.setDescricao((String) mapa.get("descricao"));
        habilidade.setEfeito((String) mapa.get("efeito"));
        return habilidade;
    }

    private static Map<String, Object> mapaDaFalha(FichaEstado.Falha falha) {
        Map<String, Object> mapa = new LinkedHashMap<>();
        mapa.put("id", falha.getId());
        mapa.put("nome", falha.getNome());
        mapa.put("grau", nomeOuNull(falha.getGrau()));
        mapa.put("descricao", falha.getDescricao());
        mapa.put("efeito", falha.getEfeito());
        return mapa;
    }

    private static FichaEstado.Falha falhaDoMapa(Map<String, Object> mapa) {
        FichaEstado.Falha falha = new FichaEstado.Falha();
        falha.setId((String) mapa.get("id"));
        falha.setNome((String) mapa.get("nome"));
        falha.setGrau(GrauHabilidade.valueOf((String) mapa.get("grau")));
        falha.setDescricao((String) mapa.get("descricao"));
        falha.setEfeito((String) mapa.get("efeito"));
        return falha;
    }

    private static Alvo alvoPapelCacador() {
        return alvoEstado(
            e -> nomeOuNull(e.getPapelCacador()),
            (e, v) -> e.setPapelCacador(v == null ? null : PapelCacador.valueOf((String) v)));
    }

    private static String nomeOuNull(Enum<?> valor) {
        return valor == null ? null : valor.name();
    }
}
