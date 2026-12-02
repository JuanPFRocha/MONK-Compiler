package ec.comp.analisador;

import ec.comp.model.TipoPalavra;
import ec.comp.model.TipoToken;
import ec.comp.model.TipoCategoria;
import ec.comp.model.Token;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Analisador semântico da linguagem MONK.
 * Recebe a mesma List<Token> do sintático (já validada sintaticamente) e percorre
 * a gramática em duas passadas:
 *   1ª) registra const, Struct, rituais (assinatura + tipo de retorno) e variáveis globais;
 *   2ª) analisa inicializadores, corpos dos rituais, expressões e comandos.
 */
public class AnalisadorSemantico {


    private static final class Tipo {
        final TipoPalavra prim;
        final String struct;
        final int ptr;
        final int dim;
        final boolean erro;
        final boolean nulo;

        private Tipo(TipoPalavra prim, String struct, int ptr, int dim, boolean erro, boolean nulo) {
            this.prim = prim;
            this.struct = struct;
            this.ptr = ptr;
            this.dim = dim;
            this.erro = erro;
            this.nulo = nulo;
        }

        static final Tipo ERRO = new Tipo(null, null, 0, 0, true, false);
        static final Tipo NULO = new Tipo(null, null, 0, 0, false, true);

        static Tipo de(TipoPalavra p) { return new Tipo(p, null, 0, 0, false, false); }
        static Tipo deStruct(String nome) { return new Tipo(null, nome, 0, 0, false, false); }

        Tipo comPtr(int delta) { return new Tipo(prim, struct, ptr + delta, dim, erro, nulo); }
        Tipo comDim(int delta) { return new Tipo(prim, struct, ptr, dim + delta, erro, nulo); }

        int nivel() { return ptr + dim; }

        boolean ehInteiro() {
            return !erro && !nulo && nivel() == 0 && struct == null
                    && (prim == TipoPalavra.INT || prim == TipoPalavra.CHAR
                    || prim == TipoPalavra.BIT || prim == TipoPalavra.BYTE);
        }
        boolean ehReal() { return !erro && !nulo && nivel() == 0 && prim == TipoPalavra.REAL; }
        boolean ehNumerico() { return ehInteiro() || ehReal(); }
        boolean ehBool() { return !erro && !nulo && nivel() == 0 && prim == TipoPalavra.BOOL; }
        boolean ehString() { return !erro && !nulo && nivel() == 0 && prim == TipoPalavra.STRING; }
        boolean ehVoid() { return !erro && !nulo && nivel() == 0 && prim == TipoPalavra.VOID; }
        boolean ehStruct() { return !erro && !nulo && nivel() == 0 && struct != null; }

        boolean mesmaBase(Tipo o) { return prim == o.prim && Objects.equals(struct, o.struct); }

        @Override
        public String toString() {
            String base = erro ? "erro" : nulo ? "NULL" : (prim != null ? prim.getLexeme() : struct);
            StringBuilder sb = new StringBuilder(base);
            for (int i = 0; i < ptr; i++) sb.append("*");
            for (int i = 0; i < dim; i++) sb.append("[]");
            return sb.toString();
        }
    }

    private static final class Param {
        final Token nome;
        final Tipo tipo;
        final boolean ehConst;

        Param(Token nome, Tipo tipo, boolean ehConst) {
            this.nome = nome;
            this.tipo = tipo;
            this.ehConst = ehConst;
        }
    }

    private static final class Simbolo {
        final TipoCategoria categoria;
        final String nome;
        final Tipo tipo;
        final boolean ehConst;
        final int linha;
        boolean usado = false;
        final List<Param> params = new ArrayList<>();                 // só ritual
        final Map<String, Tipo> campos = new LinkedHashMap<>();       // só struct

        Simbolo(TipoCategoria categoria, String nome, Tipo tipo, boolean ehConst, int linha) {
            this.categoria = categoria;
            this.nome = nome;
            this.tipo = tipo;
            this.ehConst = ehConst;
            this.linha = linha;
        }
    }

    private static final class Decl {
        Token tokTipo;
        Token nome;
        Tipo tipo;
        boolean dimVazia = false;
    }

    private static final class Pendente {
        final Tipo tipo;
        final Token token;

        Pendente(Tipo tipo, Token token) {
            this.tipo = tipo;
            this.token = token;
        }
    }

    private static final Tipo T_INT = Tipo.de(TipoPalavra.INT);
    private static final Tipo T_REAL = Tipo.de(TipoPalavra.REAL);
    private static final Tipo T_STRING = Tipo.de(TipoPalavra.STRING);
    private static final Tipo T_BOOL = Tipo.de(TipoPalavra.BOOL);
    private static final Tipo T_VOID = Tipo.de(TipoPalavra.VOID);

    private final List<Token> tokens;
    private int pos = 0;

    private final Deque<Map<String, Simbolo>> escopos = new ArrayDeque<>();
    private final Map<Token, Simbolo> assinaturas = new IdentityHashMap<>();
    private final List<Pendente> pendentes = new ArrayList<>();

    private Simbolo ritualAtual = null;
    private boolean inSpeak = false;
    private boolean lvalue = false;
    private Simbolo ultimoRoot = null;
    private Token ultimoIdTok = null;
    private String literalTexto = "";

    private final List<String> erros = new ArrayList<>();
    private final List<String> avisos = new ArrayList<>();

    public AnalisadorSemantico(List<Token> tokens) {
        this.tokens = tokens;
    }

    public List<String> getErros() { return erros; }
    public List<String> getAvisos() { return avisos; }

    private Token tokenAtual() {
        if (pos >= tokens.size()) return tokens.get(tokens.size() - 1);
        return tokens.get(pos);
    }

    private Token tokenAdiante() {
        if (pos + 1 >= tokens.size()) return tokens.get(tokens.size() - 1);
        return tokens.get(pos + 1);
    }

    private Token tokenDepois() {
        return tokens.get(Math.min(pos + 2, tokens.size() - 1));
    }
    private Token avancar() {
        Token t = tokenAtual();
        if (pos < tokens.size() - 1) pos++;
        return t;
    }

    private boolean ehFim() { return tokenAtual().getTipoToken() == TipoToken.FIM; }

    private boolean verificaTipo(TipoToken tipo) { return tokenAtual().getTipoToken() == tipo; }

    private boolean palavra(String p) {
        return verificaTipo(TipoToken.PALAVRA_RESERVADA) && tokenAtual().getToken().equals(p);
    }

    private boolean simbolo(String s) {
        return (verificaTipo(TipoToken.OPERADOR) || verificaTipo(TipoToken.DELIMITADOR))
                && tokenAtual().getToken().equals(s);
    }

    private boolean verificaTipoStruct() {
        if (!verificaTipo(TipoToken.IDENTIFICADOR)) return false;
        Token prox = tokenAdiante();
        return prox.getTipoToken() == TipoToken.IDENTIFICADOR
                || (prox.getToken().equals("*") && tokenDepois().getTipoToken() == TipoToken.IDENTIFICADOR);
    }

    private boolean ehTipoPrimitivo() {
        return verificaTipo(TipoToken.PALAVRA_RESERVADA) && TipoPalavra.isTipo(tokenAtual().getToken());
    }

    private boolean ehTipoDecl() { return ehTipoPrimitivo() || verificaTipoStruct(); }

    private boolean verificaChamada() {
        return verificaTipo(TipoToken.IDENTIFICADOR) && tokenAdiante().getToken().equals("(");
    }

    private boolean opRel() {
        return simbolo("==") || simbolo("!=") || simbolo("<") || simbolo("<=") || simbolo(">") || simbolo(">=");
    }

    private static TipoPalavra primitivo(String lexema) {
        for (TipoPalavra p : TipoPalavra.values()) {
            if (p.getLexeme().equals(lexema)) return p;
        }
        return null;
    }

    private void erro(String msg, Token t) {
        erros.add("Erro Semântico [Linha " + t.getLinha() + ", Coluna " + t.getColuna() + "]: " + msg);
    }

    private void aviso(String msg, int linha) {
        avisos.add("Aviso Semântico [Linha " + linha + "]: " + msg);
    }

    private void entrarEscopo() { escopos.push(new LinkedHashMap<>()); }

    private void sairEscopo() {
        Map<String, Simbolo> m = escopos.pop();
        for (Simbolo s : m.values()) {
            if ((s.categoria == TipoCategoria.VARIAVEL || s.categoria == TipoCategoria.PARAMETRO) && !s.usado) {
                aviso("'" + s.nome + "' (linha " + s.linha + ") nunca foi lida.", s.linha);
            }
        }
    }

    private boolean declarar(Simbolo s, Token tok) {
        Map<String, Simbolo> atual = escopos.peek();
        Simbolo ant = atual.get(s.nome);
        if (ant != null) {
            erro("'" + s.nome + "' já foi declarado neste escopo (linha " + ant.linha + ").", tok);
            return false;
        }
        atual.put(s.nome, s);
        return true;
    }

    private Simbolo buscar(String nome) {
        for (Map<String, Simbolo> e : escopos) {
            Simbolo s = e.get(nome);
            if (s != null) return s;
        }
        return null;
    }

    private Simbolo buscarStruct(String nome) {
        Simbolo s = escopos.peekLast().get(nome);
        return (s != null && s.categoria == TipoCategoria.STRUCT) ? s : null;
    }

    private void validarTipo(Tipo t, Token tok) {
        if (t.struct != null && buscarStruct(t.struct) == null) {
            erro("tipo '" + t.struct + "' não é uma struct declarada.", tok);
        }
    }

    private static boolean atribuivel(Tipo dest, Tipo orig) {
        if (dest.erro || orig.erro) return true;
        if (orig.nulo) return dest.nivel() > 0 || dest.ehString();
        if (dest.nulo || dest.ehVoid() || orig.ehVoid()) return false;
        if (dest.nivel() != orig.nivel()) return false;
        if (dest.nivel() > 0) return dest.mesmaBase(orig);
        if (dest.struct != null || orig.struct != null) {
            return dest.struct != null && dest.struct.equals(orig.struct);
        }
        if (dest.ehString()) return orig.ehString();
        if (dest.ehBool()) return orig.ehBool();
        if (dest.ehReal()) return orig.ehNumerico();
        if (dest.ehInteiro()) return orig.ehInteiro();
        return false;
    }

    private static boolean condicao(Tipo t) {
        return t.erro || t.ehBool() || t.ehNumerico() || t.nivel() > 0;
    }

    private static boolean imprimivel(Tipo t) {
        return t.ehNumerico() || t.ehBool() || t.ehString();
    }

    private static Tipo promove(Tipo a, Tipo b) {
        return (a.ehReal() || b.ehReal()) ? T_REAL : T_INT;
    }

    private void exigirCondicao(Tipo t, Token ini, String onde) {
        if (!condicao(t)) {
            erro("a condição do " + onde + " deve ser bool, numérica ou ponteiro, mas é '" + t + "'.", ini);
        }
    }

    public boolean analisa() {
        escopos.clear();
        assinaturas.clear();
        pendentes.clear();
        erros.clear();
        avisos.clear();
        pos = 0;
        ritualAtual = null;
        inSpeak = false;
        lvalue = false;
        ultimoRoot = null;
        ultimoIdTok = null;
        literalTexto = "";

        if (tokens.isEmpty()) return true;

        escopos.push(new LinkedHashMap<>());

        passo1();
        for (Pendente p : pendentes) validarTipo(p.tipo, p.token);

        pos = 0;
        passo2();

        Map<String, Simbolo> global = escopos.peekLast();
        Simbolo main = global.get("main");
        if (main == null || main.categoria != TipoCategoria.RITUAL) {
            erros.add("Erro Semântico: ritual 'main' não foi declarado.");
        }
        for (Simbolo s : global.values()) {
            if (s.categoria == TipoCategoria.VARIAVEL && !s.usado) {
                aviso("variável global '" + s.nome + "' (linha " + s.linha + ") nunca foi lida.", s.linha);
            } else if (s.categoria == TipoCategoria.RITUAL && !s.usado && !s.nome.equals("main")) {
                aviso("ritual '" + s.nome + "' (linha " + s.linha + ") nunca foi chamado.", s.linha);
            }
        }
        return erros.isEmpty();
    }

    private void passo1() {
        while (!ehFim()) {
            if (palavra(TipoPalavra.INCLUDE.getLexeme())) {
                for (int i = 0; i < 4; i++) avancar(); // include < id >
            } else if (palavra(TipoPalavra.CONST.getLexeme())) {
                registraConstante();
            } else if (palavra(TipoPalavra.STRUCT.getLexeme())) {
                registraStruct();
            } else if (palavra(TipoPalavra.RITUAL.getLexeme())) {
                registraRitual();
            } else if (ehTipoDecl()) {
                registraVarGlobal();
            } else {
                avancar();
            }
        }
    }

    private Tipo lerBase() {
        Token t = avancar();
        if (t.getTipoToken() == TipoToken.PALAVRA_RESERVADA) {
            return Tipo.de(primitivo(t.getToken()));
        }
        return Tipo.deStruct(t.getToken());
    }
    private Decl lerDeclarador(boolean analisarExpr) {
        Decl d = new Decl();
        d.tokTipo = tokenAtual();
        Tipo t = lerBase();
        while (simbolo("*")) {
            avancar();
            t = t.comPtr(1);
        }
        d.nome = avancar();
        while (simbolo("[")) {
            avancar();
            t = t.comDim(1);
            if (simbolo("]")) {
                avancar();
                d.dimVazia = true;
            } else if (analisarExpr) {
                Token ini = tokenAtual();
                Tipo ti = analisaExpressao();
                if (!ti.erro && !ti.ehInteiro()) {
                    erro("o tamanho de uma dimensão deve ser inteiro, mas é '" + ti + "'.", ini);
                }
                avancar(); // ]
            } else {
                int depth = 1;
                while (depth > 0 && !ehFim()) {
                    if (simbolo("[")) depth++;
                    else if (simbolo("]")) depth--;
                    avancar();
                }
            }
        }
        d.tipo = t;
        return d;
    }

    private void pularAtePontoVirgula() {
        int depth = 0;
        while (!ehFim()) {
            if (depth == 0 && simbolo(";")) {
                avancar();
                return;
            }
            if (simbolo("{") || simbolo("(") || simbolo("[")) depth++;
            else if (simbolo("}") || simbolo(")") || simbolo("]")) depth--;
            avancar();
        }
    }

    private void registraConstante() {
        avancar(); // const
        Decl d = lerDeclarador(false);
        pendentes.add(new Pendente(d.tipo, d.tokTipo));
        pularAtePontoVirgula();
        declarar(new Simbolo(TipoCategoria.CONSTANTE, d.nome.getToken(), d.tipo, true, d.nome.getLinha()), d.nome);
    }

    private void registraStruct() {
        avancar(); // Struct
        Token nome = avancar();
        Simbolo s = new Simbolo(TipoCategoria.STRUCT, nome.getToken(), Tipo.deStruct(nome.getToken()), false, nome.getLinha());
        declarar(s, nome);
        avancar(); // {
        while (!simbolo("}") && !ehFim()) {
            Decl d = lerDeclarador(false);
            pendentes.add(new Pendente(d.tipo, d.tokTipo));
            avancar(); // ;
            String campo = d.nome.getToken();
            if (s.campos.containsKey(campo)) {
                erro("campo '" + campo + "' duplicado na struct '" + s.nome + "'.", d.nome);
            } else {
                s.campos.put(campo, d.tipo);
            }
            if (d.tipo.struct != null && d.tipo.struct.equals(s.nome) && d.tipo.ptr == 0) {
                erro("a struct '" + s.nome + "' contém a si mesma por valor (use ponteiro).", d.nome);
            }
        }
        avancar(); // }
    }

    private void registraRitual() {
        avancar(); // ritual
        Token nome = avancar();
        avancar(); // (
        List<Param> params = new ArrayList<>();
        while (!simbolo(")") && !ehFim()) {
            boolean c = false;
            if (palavra(TipoPalavra.CONST.getLexeme())) {
                avancar();
                c = true;
            }
            Token tt = tokenAtual();
            Tipo t = lerBase();
            pendentes.add(new Pendente(t, tt));
            while (simbolo("*")) {
                avancar();
                t = t.comPtr(1);
            }
            Token pn = avancar();
            if (simbolo("[")) {
                avancar();
                avancar(); // ]
                t = t.comDim(1);
            }
            params.add(new Param(pn, t, c));
            if (simbolo(",")) avancar();
        }
        avancar(); // )

        Tipo retorno = T_VOID;
        boolean achou = false;
        int depth = 0;
        do {
            if (simbolo("{")) {
                depth++;
            } else if (simbolo("}")) {
                depth--;
            } else if (palavra(TipoPalavra.RETURN.getLexeme()) && !achou) {
                Token prox = tokenAdiante();
                if (prox.getTipoToken() == TipoToken.PALAVRA_RESERVADA && TipoPalavra.isTipo(prox.getToken())) {
                    retorno = Tipo.de(primitivo(prox.getToken()));
                    achou = true;
                }
            }
            avancar();
        } while (depth > 0 && !ehFim());

        Simbolo s = new Simbolo(TipoCategoria.RITUAL, nome.getToken(), retorno, false, nome.getLinha());
        s.params.addAll(params);
        assinaturas.put(nome, s);
        declarar(s, nome);
    }

    private void registraVarGlobal() {
        Decl d = lerDeclarador(false);
        pendentes.add(new Pendente(d.tipo, d.tokTipo));
        if (simbolo("=")) pularAtePontoVirgula();
        else avancar(); // ;
        declarar(new Simbolo(TipoCategoria.VARIAVEL, d.nome.getToken(), d.tipo, false, d.nome.getLinha()), d.nome);
    }

    private void passo2() {
        while (!ehFim()) {
            if (palavra(TipoPalavra.INCLUDE.getLexeme())) {
                for (int i = 0; i < 4; i++) avancar();
            } else if (palavra(TipoPalavra.CONST.getLexeme())) {
                analisaConstante();
            } else if (palavra(TipoPalavra.STRUCT.getLexeme())) {
                analisaStruct();
            } else if (palavra(TipoPalavra.RITUAL.getLexeme())) {
                analisaRitual();
            } else if (ehTipoDecl()) {
                analisaDeclaracaoVar(false);
            } else {
                avancar();
            }
        }
    }

    private void analisaConstante() {
        avancar();
        Decl d = lerDeclarador(true);
        if (d.tipo.nivel() > 0 || d.tipo.struct != null) {
            erro("constante '" + d.nome.getToken() + "' deve ter tipo primitivo, mas é '" + d.tipo + "'.", d.tokTipo);
        }
        avancar(); // =
        Token ini = tokenAtual();
        Tipo lit = analisaLiteral();
        if (!atribuivel(d.tipo, lit)) {
            erro("constante '" + d.nome.getToken() + "' é '" + d.tipo + "', mas o valor é '" + lit + "'.", ini);
        }
        avancar();
    }

    private Tipo analisaLiteral() {
        Token tk = tokenAtual();
        literalTexto = tk.getToken();
        if (simbolo("-")) {
            avancar();
            Token n = avancar();
            literalTexto = "-" + n.getToken();
            return n.getToken().contains(".") ? T_REAL : T_INT;
        }
        avancar();
        if (tk.getTipoToken() == TipoToken.NUMERO) return tk.getToken().contains(".") ? T_REAL : T_INT;
        if (tk.getTipoToken() == TipoToken.STRING) return T_STRING;
        if (tk.getToken().equals(TipoPalavra.TRUE.getLexeme()) || tk.getToken().equals(TipoPalavra.FALSE.getLexeme())) {
            return T_BOOL;
        }
        if (tk.getToken().equals(TipoPalavra.NULL.getLexeme())) return Tipo.NULO;
        return Tipo.ERRO;
    }

    private void analisaStruct() {
        avancar();
        avancar();
        avancar();
        while (!simbolo("}") && !ehFim()) {
            Decl d = lerDeclarador(true);
            avancar(); // ;
            if (d.dimVazia) {
                erro("o campo '" + d.nome.getToken() + "' precisa de tamanho em todas as dimensões.", d.nome);
            }
        }
        avancar();
    }

    private void analisaRitual() {
        avancar();
        Simbolo s = assinaturas.get(tokenAtual());
        avancar();
        avancar();
        while (!simbolo(")") && !ehFim()) avancar();
        avancar();

        ritualAtual = s;
        entrarEscopo();
        if (s != null) {
            for (Param p : s.params) {
                declarar(new Simbolo(TipoCategoria.PARAMETRO, p.nome.getToken(), p.tipo, p.ehConst, p.nome.getLinha()), p.nome);
            }
        }
        boolean terminaComReturn = analisaBloco(false);
        sairEscopo();

        if (s != null && !s.tipo.ehVoid() && !terminaComReturn) {
            aviso("o ritual '" + s.nome + "' retorna '" + s.tipo + "', mas o corpo pode terminar sem 'return'.", s.linha);
        }
        ritualAtual = null;
    }

    private void analisaDeclaracaoVar(boolean local) {
        Decl d = lerDeclarador(true);
        if (local) validarTipo(d.tipo, d.tokTipo);
        if (simbolo("=")) {
            avancar();
            analisaInicializador(d.tipo);
        } else if (d.dimVazia) {
            erro("o vetor '" + d.nome.getToken() + "' sem tamanho precisa de inicializador.", d.nome);
        }
        avancar();
        if (local) {
            declarar(new Simbolo(TipoCategoria.VARIAVEL, d.nome.getToken(), d.tipo, false, d.nome.getLinha()), d.nome);
        }
    }

    private void analisaInicializador(Tipo esp) {
        if (simbolo("{")) {
            Token ab = avancar();
            boolean vetor = !esp.erro && esp.dim > 0;
            boolean struct = !esp.erro && esp.ehStruct();
            if (!esp.erro && !vetor && !struct) {
                erro("inicializador com chaves não se aplica ao tipo '" + esp + "'.", ab);
            }
            List<Tipo> campos = null;
            if (struct) {
                Simbolo ss = buscarStruct(esp.struct);
                if (ss != null) campos = new ArrayList<>(ss.campos.values());
            }
            int i = 0;
            boolean excesso = false;
            while (true) {
                Tipo elem = Tipo.ERRO;
                if (vetor) {
                    elem = esp.comDim(-1);
                } else if (campos != null) {
                    if (i < campos.size()) {
                        elem = campos.get(i);
                    } else if (!excesso) {
                        erro("valores demais no inicializador de '" + esp + "'.", tokenAtual());
                        excesso = true;
                    }
                }
                analisaInicializador(elem);
                i++;
                if (simbolo(",")) avancar();
                else break;
            }
            avancar();
            return;
        }
        Token ini = tokenAtual();
        Tipo t = analisaExpressao();
        if (esp.erro || t.erro) return;
        if (esp.dim > 0) {
            if (esp.dim == 1 && esp.ptr == 0 && esp.prim == TipoPalavra.CHAR && t.ehString()) return;
            erro("o vetor '" + esp + "' exige inicializador entre chaves {...}.", ini);
            return;
        }
        if (!atribuivel(esp, t)) {
            erro("incompatibilidade no inicializador: esperado '" + esp + "', obtido '" + t + "'.", ini);
        }
    }

    private boolean analisaBloco(boolean novoEscopo) {
        avancar(); // {
        if (novoEscopo) entrarEscopo();
        boolean ret = false;
        while (!simbolo("}") && !ehFim()) {
            ret = analisaComando();
        }
        avancar(); // }
        if (novoEscopo) sairEscopo();
        return ret;
    }

    private void analisaBlocoOuComando() {
        if (simbolo("{")) {
            analisaBloco(true);
        } else {
            entrarEscopo();
            analisaComando();
            sairEscopo();
        }
    }

    private boolean analisaComando() {
        if (ehTipoDecl()) {
            analisaDeclaracaoVar(true);
        } else if (verificaChamada()) {
            analisaChamada();
            avancar(); // ;
        } else if (simbolo("*") || verificaTipo(TipoToken.IDENTIFICADOR)) {
            analisaAtribuicaoOuIncremento();
            avancar(); // ;
        } else if (palavra(TipoPalavra.SPEAK.getLexeme())) {
            analisaSpeak();
            avancar();
        } else if (palavra(TipoPalavra.LISTEN.getLexeme())) {
            analisaListen();
            avancar();
        } else if (palavra(TipoPalavra.RETURN.getLexeme())) {
            analisaReturn();
            return true;
        } else if (palavra(TipoPalavra.FOR.getLexeme())) {
            analisaFor();
        } else if (palavra(TipoPalavra.WHILE.getLexeme())) {
            analisaWhile();
        } else if (palavra(TipoPalavra.DO.getLexeme())) {
            analisaDoWhile();
        } else if (palavra(TipoPalavra.IF.getLexeme())) {
            analisaIf();
        } else if (palavra(TipoPalavra.SWITCH.getLexeme())) {
            analisaSwitch();
        } else {
            avancar();
        }
        return false;
    }


    private Tipo analisaAlvo() {
        int estrelas = 0;
        Token opEstrela = tokenAtual();
        while (simbolo("*")) {
            avancar();
            estrelas++;
        }
        Tipo t = analisaAcesso();
        Simbolo root = ultimoRoot;
        Token id = ultimoIdTok;
        for (int i = 0; i < estrelas; i++) t = desreferencia(t, opEstrela);
        if (estrelas > 0 && root != null) root.usado = true;
        ultimoRoot = root;
        ultimoIdTok = id;
        return t;
    }

    private Tipo analisaAcesso() {
        Token id = avancar();
        Simbolo s = buscar(id.getToken());
        Tipo t;
        Simbolo root = null;
        if (s == null) {
            erro("'" + id.getToken() + "' não foi declarado.", id);
            t = Tipo.ERRO;
        } else if (s.categoria == TipoCategoria.RITUAL || s.categoria == TipoCategoria.STRUCT) {
            erro("'" + id.getToken() + "' é um " + (s.categoria == TipoCategoria.RITUAL ? "ritual" : "struct")
                    + " e não pode ser usado como variável.", id);
            t = Tipo.ERRO;
        } else {
            t = s.tipo;
            root = s;
        }
        boolean temSufixo = false;
        while (verificaSufixo()) {
            t = analisaSufixo(t);
            temSufixo = true;
        }
        if (temSufixo && root != null) root.usado = true;
        ultimoRoot = root;
        ultimoIdTok = id;
        return t;
    }

    private void verificaModificavel(Simbolo root, Token id, Tipo t) {
        if (root == null || t.erro) return;
        if (root.categoria == TipoCategoria.CONSTANTE || root.ehConst) {
            erro("'" + root.nome + "' é constante e não pode ser modificado.", id);
        } else if (t.dim > 0) {
            erro("o vetor '" + id.getToken() + "' não pode ser usado como um todo neste comando.", id);
        }
    }

    private void checaDivZero() {
        Token t = tokenAtual();
        if (t.getTipoToken() == TipoToken.NUMERO) {
            try {
                if (Double.parseDouble(t.getToken()) == 0.0) erro("divisão por zero constante.", t);
            } catch (NumberFormatException ignorado) {
                // lexema não numérico: nada a checar
            }
        }
    }

    private void analisaAtribuicaoOuIncremento() {
        Tipo alvo = analisaAlvo();
        Simbolo root = ultimoRoot;
        Token id = ultimoIdTok;

        if (simbolo("++") || simbolo("--")) {
            Token op = avancar();
            if (!alvo.erro && !(alvo.ehNumerico() || (alvo.ptr > 0 && alvo.dim == 0))) {
                erro("o operador '" + op.getToken() + "' exige variável numérica, mas o alvo é '" + alvo + "'.", op);
            }
            verificaModificavel(root, id, alvo);
            return;
        }

        Token op = avancar();
        String o = op.getToken();
        if (o.equals("/=")) checaDivZero();
        Token ini = tokenAtual();
        Tipo e = analisaExpressao();
        verificaModificavel(root, id, alvo);
        if (alvo.erro || e.erro) return;

        switch (o) {
            case "=":
                if (!atribuivel(alvo, e)) {
                    erro("incompatibilidade de tipos: não é possível atribuir '" + e + "' a '" + alvo + "'.", op);
                }
                break;
            case "+=":
            case "-=":
                if (alvo.ehString() && o.equals("+=")) {
                    if (!imprimivel(e)) erro("não é possível concatenar '" + e + "' a uma string.", ini);
                } else if (alvo.ehNumerico()) {
                    if (!e.ehNumerico()) erro("o operador '" + o + "' exige valor numérico, mas é '" + e + "'.", ini);
                    else if (alvo.ehInteiro() && e.ehReal()) erro("perda de precisão: não é possível aplicar 'real' a '" + alvo + "' com '" + o + "'.", op);
                } else if (alvo.ptr > 0 && alvo.dim == 0) {
                    if (!e.ehInteiro()) erro("aritmética de ponteiro exige inteiro, mas é '" + e + "'.", ini);
                } else {
                    erro("o operador '" + o + "' não se aplica a '" + alvo + "'.", op);
                }
                break;
            default: // *= /=
                if (!alvo.ehNumerico() || !e.ehNumerico()) {
                    erro("o operador '" + o + "' exige valores numéricos ('" + alvo + "' e '" + e + "').", op);
                } else if (alvo.ehInteiro() && e.ehReal()) {
                    erro("perda de precisão: não é possível aplicar 'real' a '" + alvo + "' com '" + o + "'.", op);
                }
                break;
        }
    }

    private void analisaSpeak() {
        avancar(); // speak
        avancar(); // (
        Token ini = tokenAtual();
        inSpeak = true;
        Tipo t = analisaExpressao();
        inSpeak = false;
        avancar(); // )
        if (!t.erro && (t.ehVoid() || t.ehStruct())) {
            erro("não é possível imprimir um valor do tipo '" + t + "'.", ini);
        }
    }

    private void analisaFormato(Tipo t) {
        Token ab = avancar(); // {
        avancar(); // :
        avancar(); // .
        Token n = avancar(); // numero
        avancar(); // }
        if (!t.erro && !t.ehNumerico()) {
            erro("o formato '{:.N}' só pode ser usado em valor numérico, mas o valor é '" + t + "'.", ab);
        }
        if (n.getToken().contains(".")) {
            erro("o número de casas decimais do formato deve ser inteiro.", n);
        }
    }

    private void analisaListen() {
        avancar();
        avancar();
        Token ini = tokenAtual();
        Tipo t = analisaAlvo();
        Simbolo root = ultimoRoot;
        Token id = ultimoIdTok;
        avancar();
        verificaModificavel(root, id, t);
        if (!t.erro && (t.nivel() > 0 || t.ehStruct() || t.ehVoid())) {
            erro("listen exige variável escalar, mas o alvo é '" + t + "'.", ini);
        }
    }

    private void analisaReturn() {
        Token ret = avancar();
        if (ehTipoPrimitivo()) {
            Token tt = avancar();
            Tipo escrito = Tipo.de(primitivo(tt.getToken()));
            Token ini = tokenAtual();
            Tipo e = analisaExpressao();
            if (ritualAtual != null && !ritualAtual.tipo.mesmaBase(escrito)) {
                erro("o tipo do return ('" + escrito + "') difere do tipo de retorno do ritual '"
                        + ritualAtual.nome + "' ('" + ritualAtual.tipo + "').", tt);
            }
            if (!e.erro && !atribuivel(escrito, e)) {
                erro("o valor do return é '" + e + "', incompatível com o tipo declarado '" + escrito + "'.", ini);
            }
        } else if (ritualAtual != null && !ritualAtual.tipo.ehVoid()) {
            erro("o ritual '" + ritualAtual.nome + "' retorna '" + ritualAtual.tipo + "', mas este return não informa valor.", ret);
        }
        avancar();
    }

    private void analisaFor() {
        avancar();
        avancar();
        entrarEscopo();
        if (!simbolo(";")) {
            if (ehTipoDecl()) {
                Decl d = lerDeclarador(true);
                validarTipo(d.tipo, d.tokTipo);
                avancar();
                Token ini = tokenAtual();
                Tipo t = analisaExpressao();
                if (!atribuivel(d.tipo, t)) {
                    erro("incompatibilidade: '" + d.nome.getToken() + "' é '" + d.tipo + "', mas o valor é '" + t + "'.", ini);
                }
                declarar(new Simbolo(TipoCategoria.VARIAVEL, d.nome.getToken(), d.tipo, false, d.nome.getLinha()), d.nome);
            } else {
                analisaAtribuicaoOuIncremento();
            }
        }
        avancar();
        if (!simbolo(";")) {
            Token ini = tokenAtual();
            exigirCondicao(analisaExpressao(), ini, "for");
        }
        avancar();
        if (!simbolo(")")) analisaAtribuicaoOuIncremento();
        avancar();
        analisaBlocoOuComando();
        sairEscopo();
    }

    private void analisaWhile() {
        avancar();
        avancar();
        Token ini = tokenAtual();
        exigirCondicao(analisaExpressao(), ini, "while");
        avancar();
        analisaBlocoOuComando();
    }

    private void analisaDoWhile() {
        avancar();
        analisaBlocoOuComando();
        avancar();
        avancar();
        Token ini = tokenAtual();
        exigirCondicao(analisaExpressao(), ini, "do-while");
        avancar();
        avancar();
    }

    private void analisaIf() {
        avancar();
        avancar();
        Token ini = tokenAtual();
        exigirCondicao(analisaExpressao(), ini, "if");
        avancar();
        analisaBlocoOuComando();
        if (palavra(TipoPalavra.ELSE.getLexeme())) {
            avancar();
            analisaBlocoOuComando();
        }
    }

    private void analisaSwitch() {
        avancar();
        avancar();
        Token ini = tokenAtual();
        Tipo st = analisaExpressao();
        avancar();
        avancar();
        if (!st.erro && (st.nivel() > 0 || st.ehReal() || st.ehStruct() || st.ehVoid())) {
            erro("switch não aceita expressão do tipo '" + st + "'.", ini);
        }
        Set<String> vistos = new HashSet<>();
        while (palavra(TipoPalavra.CASE.getLexeme())) {
            avancar();
            avancar();
            Token lt = tokenAtual();
            Tipo lit = analisaLiteral();
            String texto = literalTexto;
            avancar();
            if (lit.nulo) {
                erro("NULL não pode ser usado como valor de case.", lt);
            } else if (!st.erro && !lit.erro && !atribuivel(st, lit)) {
                erro("o case é '" + lit + "', incompatível com o switch '" + st + "'.", lt);
            }
            if (!vistos.add(texto)) {
                erro("valor de case duplicado: " + texto + ".", lt);
            }
            analisaBloco(true);
        }
        if (palavra(TipoPalavra.DEFAULT.getLexeme())) {
            avancar();
            analisaBloco(true);
        }
        avancar();
    }

    private Tipo analisaExpressao() {
        Tipo t = analisaTermoE();
        while (simbolo("||")) {
            Token op = avancar();
            Tipo d = analisaTermoE();
            checaLogico(op, t, d);
            t = T_BOOL;
            lvalue = false;
        }
        return t;
    }

    private Tipo analisaTermoE() {
        Tipo t = analisaComparacao();
        while (simbolo("&&")) {
            Token op = avancar();
            Tipo d = analisaComparacao();
            checaLogico(op, t, d);
            t = T_BOOL;
            lvalue = false;
        }
        return t;
    }

    private void checaLogico(Token op, Tipo a, Tipo b) {
        if (!condicao(a) || !condicao(b)) {
            erro("o operador '" + op.getToken() + "' exige operandos bool ou numéricos ('" + a + "' e '" + b + "').", op);
        }
    }

    private Tipo analisaComparacao() {
        Tipo t = analisaSoma();
        if (opRel()) {
            Token op = avancar();
            Tipo d = analisaSoma();
            checaRelacional(op, t, d);
            t = T_BOOL;
            lvalue = false;
        }
        return t;
    }

    private void checaRelacional(Token op, Tipo a, Tipo b) {
        if (a.erro || b.erro) return;
        boolean ok;
        String o = op.getToken();
        if (o.equals("==") || o.equals("!=")) {
            ok = (a.ehNumerico() && b.ehNumerico())
                    || (a.ehBool() && b.ehBool())
                    || (a.ehString() && b.ehString())
                    || ((a.nivel() > 0 || a.nulo) && (b.nivel() > 0 || b.nulo));
        } else {
            ok = a.ehNumerico() && b.ehNumerico();
        }
        if (!ok) erro("o operador '" + o + "' não se aplica a '" + a + "' e '" + b + "'.", op);
    }

    private Tipo analisaSoma() {
        Tipo t = analisaProduto();
        while (simbolo("+") || simbolo("-")) {
            Token op = avancar();
            Tipo d = analisaProduto();
            t = tipoSoma(op, t, d);
            lvalue = false;
        }
        return t;
    }

    private Tipo tipoSoma(Token op, Tipo a, Tipo b) {
        if (a.erro || b.erro) return Tipo.ERRO;
        boolean mais = op.getToken().equals("+");
        if (mais && (a.ehString() || b.ehString())) {
            if (imprimivel(a) && imprimivel(b)) return T_STRING;
        } else if (a.ehNumerico() && b.ehNumerico()) {
            return promove(a, b);
        } else if (a.nivel() > 0 && b.ehInteiro()) {
            return a;
        } else if (mais && b.nivel() > 0 && a.ehInteiro()) {
            return b;
        } else if (!mais && a.nivel() > 0 && b.nivel() > 0 && a.mesmaBase(b)) {
            return T_INT;
        }
        erro("o operador '" + op.getToken() + "' não se aplica a '" + a + "' e '" + b + "'.", op);
        return Tipo.ERRO;
    }

    private Tipo analisaProduto() {
        Tipo t = analisaUnario();
        while (simbolo("*") || simbolo("/") || simbolo("%")) {
            Token op = avancar();
            if (!op.getToken().equals("*")) checaDivZero();
            Tipo d = analisaUnario();
            t = tipoProduto(op, t, d);
            lvalue = false;
        }
        return t;
    }

    private Tipo tipoProduto(Token op, Tipo a, Tipo b) {
        if (a.erro || b.erro) return Tipo.ERRO;
        boolean resto = op.getToken().equals("%");
        if (resto && a.ehInteiro() && b.ehInteiro()) return T_INT;
        if (!resto && a.ehNumerico() && b.ehNumerico()) return promove(a, b);
        erro("o operador '" + op.getToken() + "' " + (resto ? "exige inteiros" : "exige valores numéricos")
                + " ('" + a + "' e '" + b + "').", op);
        return Tipo.ERRO;
    }

    private Tipo analisaUnario() {
        if (simbolo("!") || simbolo("-") || simbolo("&") || simbolo("*")) {
            Token op = avancar();
            Tipo t = analisaUnario();
            String o = op.getToken();
            switch (o) {
                case "!":
                    if (!condicao(t)) erro("o operador '!' exige bool ou numérico, mas o valor é '" + t + "'.", op);
                    lvalue = false;
                    return T_BOOL;
                case "-":
                    lvalue = false;
                    if (t.erro) return Tipo.ERRO;
                    if (!t.ehNumerico()) {
                        erro("o operador '-' exige valor numérico, mas o valor é '" + t + "'.", op);
                        return Tipo.ERRO;
                    }
                    return promove(t, t);
                case "&":
                    if (!t.erro && !lvalue) erro("o operador '&' exige uma variável ou elemento.", op);
                    lvalue = false;
                    return t.erro ? Tipo.ERRO : t.comPtr(1);
                default: // "*"
                    Tipo r = desreferencia(t, op);
                    lvalue = true;
                    return r;
            }
        }
        return analisaFator();
    }

    private Tipo desreferencia(Tipo t, Token op) {
        if (t.erro) return Tipo.ERRO;
        if (t.nivel() == 0) {
            erro("o operador '*' exige ponteiro ou vetor, mas o valor é '" + t + "'.", op);
            return Tipo.ERRO;
        }
        return t.dim > 0 ? t.comDim(-1) : t.comPtr(-1);
    }

    private boolean verificaSufixo() {
        return simbolo("[") || (simbolo(".") && tokenAdiante().getTipoToken() == TipoToken.IDENTIFICADOR);
    }

    private Tipo analisaFator() {
        Tipo t;
        Token tk = tokenAtual();
        if (tk.getTipoToken() == TipoToken.NUMERO) {
            avancar();
            t = tk.getToken().contains(".") ? T_REAL : T_INT;
            lvalue = false;
        } else if (tk.getTipoToken() == TipoToken.STRING) {
            avancar();
            t = T_STRING;
            lvalue = false;
        } else if (palavra(TipoPalavra.TRUE.getLexeme()) || palavra(TipoPalavra.FALSE.getLexeme())) {
            avancar();
            t = T_BOOL;
            lvalue = false;
        } else if (palavra(TipoPalavra.NULL.getLexeme())) {
            avancar();
            t = Tipo.NULO;
            lvalue = false;
        } else if (verificaChamada()) {
            t = analisaChamada();
        } else if (verificaTipo(TipoToken.IDENTIFICADOR)) {
            t = analisaIdentificadorValor();
        } else if (simbolo("(")) {
            avancar();
            t = analisaExpressao();
            avancar(); // )
        } else {
            avancar();
            t = Tipo.ERRO;
            lvalue = false;
        }

        while (verificaSufixo()) {
            t = analisaSufixo(t);
            lvalue = true;
        }
        if (inSpeak && simbolo("{")) {
            analisaFormato(t);
        }
        return t;
    }

    private Tipo analisaIdentificadorValor() {
        Token id = avancar();
        Simbolo s = buscar(id.getToken());
        lvalue = true;
        if (s == null) {
            erro("'" + id.getToken() + "' não foi declarado.", id);
            return Tipo.ERRO;
        }
        if (s.categoria == TipoCategoria.RITUAL) {
            erro("'" + id.getToken() + "' é um ritual; use '" + id.getToken() + "(...)' para chamá-lo.", id);
            lvalue = false;
            return Tipo.ERRO;
        }
        if (s.categoria == TipoCategoria.STRUCT) {
            erro("'" + id.getToken() + "' é uma struct e não pode ser usada como valor.", id);
            lvalue = false;
            return Tipo.ERRO;
        }
        s.usado = true;
        return s.tipo;
    }

    private Tipo analisaSufixo(Tipo t) {
        if (simbolo("[")) {
            Token ab = avancar();
            Token ini = tokenAtual();
            Tipo idx = analisaExpressao();
            avancar(); // ]
            if (!idx.erro && !idx.ehInteiro()) {
                erro("o índice deve ser inteiro, mas é '" + idx + "'.", ini);
            }
            if (t.erro) return Tipo.ERRO;
            if (t.nivel() == 0) {
                erro("indexação '[]' em valor que não é vetor nem ponteiro ('" + t + "').", ab);
                return Tipo.ERRO;
            }
            return t.dim > 0 ? t.comDim(-1) : t.comPtr(-1);
        }
        avancar(); // .
        Token campo = avancar();
        if (t.erro) return Tipo.ERRO;
        if (t.struct == null || t.dim > 0 || t.ptr > 1) {
            erro("o operador '.' exige struct ou ponteiro para struct, mas o valor é '" + t + "'.", campo);
            return Tipo.ERRO;
        }
        Simbolo s = buscarStruct(t.struct);
        if (s == null) return Tipo.ERRO;
        Tipo ct = s.campos.get(campo.getToken());
        if (ct == null) {
            erro("a struct '" + s.nome + "' não possui o campo '" + campo.getToken() + "'.", campo);
            return Tipo.ERRO;
        }
        return ct;
    }

    private Tipo analisaChamada() {
        Token nome = avancar();
        avancar();
        List<Tipo> tipos = new ArrayList<>();
        List<Token> inicios = new ArrayList<>();
        while (!simbolo(")") && !ehFim()) {
            inicios.add(tokenAtual());
            tipos.add(analisaExpressao());
            if (simbolo(",")) avancar();
        }
        avancar();
        lvalue = false;

        Simbolo s = buscar(nome.getToken());
        if (s == null) {
            erro("o ritual '" + nome.getToken() + "' não foi declarado.", nome);
            return Tipo.ERRO;
        }
        if (s.categoria != TipoCategoria.RITUAL) {
            erro("'" + nome.getToken() + "' não é um ritual.", nome);
            return Tipo.ERRO;
        }
        s.usado = true;
        if (tipos.size() != s.params.size()) {
            erro("número incorreto de argumentos em '" + s.nome + "': esperado " + s.params.size()
                    + ", fornecido " + tipos.size() + ".", nome);
        } else {
            for (int i = 0; i < tipos.size(); i++) {
                Tipo esp = s.params.get(i).tipo;
                Tipo arg = tipos.get(i);
                if (!atribuivel(esp, arg)) {
                    erro("argumento " + (i + 1) + " de '" + s.nome + "': esperado '" + esp + "', obtido '" + arg + "'.",
                            inicios.get(i));
                }
            }
        }
        return s.tipo;
    }
}