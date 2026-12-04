package ec.comp.analisador;

import ec.comp.model.TipoPalavra;
import ec.comp.model.TipoToken;
import ec.comp.model.Token;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class GeradorCodigo {

    private final List<Token> tokens;
    private int pos = 0;
    private int nivelIndentacao = 0;
    private final StringBuilder codigoPython = new StringBuilder();

    private final Set<String> estruturas = new HashSet<>();
    private final List<String> globais = new ArrayList<>();
    private boolean inSpeak = false;
    private int contSwitch = 0;

    public GeradorCodigo(List<Token> tokens) {
        this.tokens = tokens;
    }

    private Token tokenAtual() {
        if (pos >= tokens.size()) {
            return tokens.get(tokens.size() - 1);
        }
        return tokens.get(pos);
    }

    private Token tokenAdiante() {
        if (pos + 1 >= tokens.size()) {
            return tokens.get(tokens.size() - 1);
        }
        return tokens.get(pos + 1);
    }

    private Token tokenDepois() {
        return tokens.get(Math.min(pos + 2, tokens.size() - 1));
    }

    private boolean verificaTipo(TipoToken tipo) {
        return tokenAtual().getTipoToken() == tipo;
    }

    private boolean verificaPalavra(String p) {
        return verificaTipo(TipoToken.PALAVRA_RESERVADA) && tokenAtual().getToken().equals(p);
    }

    private boolean verificaSimbolo(String s) {
        return tokenAtual().getTipoToken() != TipoToken.STRING && tokenAtual().getToken().equals(s);
    }

    private Token consumirPorTipo(TipoToken tipoEsperado) {
        Token token = tokenAtual();
        if (token.getTipoToken() == tipoEsperado) {
            pos++;
            return token;
        }
        throw new RuntimeException("Erro na Geração de Código [Linha " + token.getLinha() + ", Coluna "
                + token.getColuna() + "]: Token esperado: " + tipoEsperado);
    }

    private Token consumirPalavra(String palavra) {
        Token token = tokenAtual();
        if (verificaPalavra(palavra)) {
            pos++;
            return token;
        }
        throw new RuntimeException("Erro na Geração de Código [Linha " + token.getLinha() + ", Coluna "
                + token.getColuna() + "]: Token esperado: " + palavra);
    }

    private Token consumirSimbolo(String sim) {
        Token token = tokenAtual();
        if (verificaSimbolo(sim)) {
            pos++;
            return token;
        }
        throw new RuntimeException("Erro na Geração de Código [Linha " + token.getLinha() + ", Coluna "
                + token.getColuna() + "]: Token esperado: " + sim);
    }

    private boolean verificaTipoStruct() {
        if (!verificaTipo(TipoToken.IDENTIFICADOR)) return false;
        Token prox = tokenAdiante();
        return prox.getTipoToken() == TipoToken.IDENTIFICADOR
                || (prox.getToken().equals("*") && tokenDepois().getTipoToken() == TipoToken.IDENTIFICADOR);
    }

    private boolean ehTipo() {
        return (verificaTipo(TipoToken.PALAVRA_RESERVADA) && TipoPalavra.isTipo(tokenAtual().getToken()))
                || verificaTipoStruct();
    }

    private String consumirTipo() {
        return tokenAtual().getTipoToken() == TipoToken.FIM ? "" : tokens.get(pos++).getToken();
    }

    private boolean verificaChamada() {
        return verificaTipo(TipoToken.IDENTIFICADOR) && tokenAdiante().getToken().equals("(");
    }

    private boolean verificaSufixo() {
        return verificaSimbolo("[")
                || (verificaSimbolo(".") && tokenAdiante().getTipoToken() == TipoToken.IDENTIFICADOR);
    }

    private boolean verificaOpRel() {
        return verificaSimbolo("==") || verificaSimbolo("!=") || verificaSimbolo("<")
                || verificaSimbolo("<=") || verificaSimbolo(">") || verificaSimbolo(">=");
    }


    private void escreverIndentacao() {
        for (int i = 0; i < nivelIndentacao; i++) {
            codigoPython.append("    ");
        }
    }

    private void escreverLinha(String texto) {
        escreverIndentacao();
        codigoPython.append(texto).append("\n");
    }

    private void escreverLinhaEmBranco() {
        codigoPython.append("\n");
    }

    public String gerar() {
        codigoPython.setLength(0);
        estruturas.clear();
        globais.clear();
        pos = 0;
        nivelIndentacao = 0;
        contSwitch = 0;

        coletarGlobais();
        pos = 0;
        gerarPrograma();
        return codigoPython.toString();
    }

    private void coletarGlobais() {
        while (!verificaTipo(TipoToken.FIM)) {
            if (verificaPalavra("include") || verificaPalavra("const")) {
                pularAtePontoVirgulaOuFecha();
            } else if (verificaPalavra("Struct")) {
                pos++;
                estruturas.add(consumirPorTipo(TipoToken.IDENTIFICADOR).getToken());
                while (!verificaSimbolo("}") && !verificaTipo(TipoToken.FIM)) pos++;
                pos++;
            } else if (verificaPalavra("ritual")) {
                while (!verificaSimbolo("{") && !verificaTipo(TipoToken.FIM)) pos++;
                int depth = 0;
                do {
                    if (verificaSimbolo("{")) depth++;
                    else if (verificaSimbolo("}")) depth--;
                    pos++;
                } while (depth > 0 && !verificaTipo(TipoToken.FIM));
            } else if (ehTipo()) {
                pos++;
                if (verificaSimbolo("*")) pos++;
                globais.add(tokenAtual().getToken());
                pularAtePontoVirgulaOuFecha();
            } else {
                pos++;
            }
        }
    }

    private void pularAtePontoVirgulaOuFecha() {
        int depth = 0;
        while (!verificaTipo(TipoToken.FIM)) {
            if (depth == 0 && verificaSimbolo(";")) {
                pos++;
                return;
            }
            if (verificaSimbolo("{") || verificaSimbolo("(") || verificaSimbolo("[")) depth++;
            else if (verificaSimbolo("}") || verificaSimbolo(")") || verificaSimbolo("]")) depth--;
            pos++;
        }
    }

    private void gerarPrograma() {
        escreverLinha("# ==========================================");
        escreverLinha("# Programa MONK convertido para Python");
        escreverLinha("# ==========================================");
        escreverLinha("def ler():");
        escreverLinha("    valor = input()");
        escreverLinha("    try:");
        escreverLinha("        return int(valor)");
        escreverLinha("    except ValueError:");
        escreverLinha("        try:");
        escreverLinha("            return float(valor)");
        escreverLinha("        except ValueError:");
        escreverLinha("            return valor");
        escreverLinhaEmBranco();

        boolean temMain = false;
        while (!verificaTipo(TipoToken.FIM)) {
            if (verificaPalavra("include")) {
                gerarBiblioteca();
            } else if (verificaPalavra("const")) {
                gerarConstante();
            } else if (verificaPalavra("Struct")) {
                gerarStruct();
            } else if (verificaPalavra("ritual")) {
                if (tokenAdiante().getToken().equals("main")) temMain = true;
                gerarRitual();
            } else {
                gerarDeclaracaoVar();
            }
        }

        if (temMain) {
            escreverLinhaEmBranco();
            escreverLinha("if __name__ == \"__main__\":");
            nivelIndentacao++;
            escreverLinha("main()");
            nivelIndentacao--;
        }
    }

    private void gerarBiblioteca() {
        consumirPalavra("include");
        consumirSimbolo("<");
        String nome = consumirPorTipo(TipoToken.IDENTIFICADOR).getToken();
        consumirSimbolo(">");
        escreverLinha("# include <" + nome + ">");
    }

    private void gerarConstante() {
        consumirPalavra("const");
        consumirTipo();
        String nome = consumirPorTipo(TipoToken.IDENTIFICADOR).getToken();
        consumirSimbolo("=");
        String valor = gerarLiteral();
        consumirSimbolo(";");
        escreverLinha(nome + " = " + valor);
    }

    private String gerarLiteral() {
        if (verificaSimbolo("-")) {
            pos++;
            return "-" + consumirPorTipo(TipoToken.NUMERO).getToken();
        }
        if (verificaPalavra("NULL")) {
            pos++;
            return "None";
        }
        return tokens.get(pos++).getToken();
    }

    private void gerarStruct() {
        consumirPalavra("Struct");
        String nome = consumirPorTipo(TipoToken.IDENTIFICADOR).getToken();
        consumirSimbolo("{");

        List<String> campos = new ArrayList<>();
        List<String> padroes = new ArrayList<>();
        while (ehTipo()) {
            String tipo = consumirTipo();
            boolean ponteiro = false;
            if (verificaSimbolo("*")) {
                consumirSimbolo("*");
                ponteiro = true;
            }
            campos.add(consumirPorTipo(TipoToken.IDENTIFICADOR).getToken());
            List<String> dims = gerarDimensoes();
            consumirSimbolo(";");
            padroes.add(valorPadrao(tipo, ponteiro, dims));
        }
        consumirSimbolo("}");

        escreverLinha("class " + nome + ":");
        nivelIndentacao++;
        StringBuilder params = new StringBuilder("self");
        for (String c : campos) params.append(", ").append(c).append("=None");
        escreverLinha("def __init__(" + params + "):");
        nivelIndentacao++;
        for (int i = 0; i < campos.size(); i++) {
            String c = campos.get(i);
            escreverLinha("self." + c + " = " + c + " if " + c + " is not None else " + padroes.get(i));
        }
        if (campos.isEmpty()) escreverLinha("pass");
        nivelIndentacao -= 2;
        escreverLinhaEmBranco();
    }

    private List<String> gerarDimensoes() {
        List<String> dims = new ArrayList<>();
        while (verificaSimbolo("[")) {
            consumirSimbolo("[");
            if (verificaSimbolo("]")) dims.add("0");
            else dims.add(gerarExpressao());
            consumirSimbolo("]");
        }
        return dims;
    }

    private String valorPadrao(String tipo, boolean ponteiro, List<String> dims) {
        String base;
        if (ponteiro) base = "None";
        else if (tipo.equals("real")) base = "0.0";
        else if (tipo.equals("string")) base = "\"\"";
        else if (tipo.equals("bool")) base = "False";
        else if (estruturas.contains(tipo)) base = tipo + "()";
        else base = "0";

        for (int i = dims.size() - 1; i >= 0; i--) {
            base = "[" + base + " for _ in range(" + dims.get(i) + ")]";
        }
        return base;
    }

    private void gerarDeclaracaoVar() {
        String tipo = consumirTipo();
        boolean ponteiro = false;
        if (verificaSimbolo("*")) {
            consumirSimbolo("*");
            ponteiro = true;
        }
        String nome = consumirPorTipo(TipoToken.IDENTIFICADOR).getToken();
        List<String> dims = gerarDimensoes();

        String valor;
        if (verificaSimbolo("=")) {
            consumirSimbolo("=");
            valor = gerarInicializador(tipo, dims.size());
        } else {
            valor = valorPadrao(tipo, ponteiro, dims);
        }
        consumirSimbolo(";");
        escreverLinha(nome + " = " + valor);
    }

    private String gerarInicializador(String tipo, int dimsRestantes) {
        if (!verificaSimbolo("{")) {
            return gerarExpressao();
        }
        consumirSimbolo("{");
        List<String> itens = new ArrayList<>();
        String tipoItem = dimsRestantes > 0 ? tipo : "?";
        int dimsItem = dimsRestantes > 0 ? dimsRestantes - 1 : 0;
        itens.add(gerarInicializador(tipoItem, dimsItem));
        while (verificaSimbolo(",")) {
            consumirSimbolo(",");
            itens.add(gerarInicializador(tipoItem, dimsItem));
        }
        consumirSimbolo("}");

        String lista = String.join(", ", itens);
        if (dimsRestantes == 0 && estruturas.contains(tipo)) {
            return tipo + "(" + lista + ")";
        }
        return "[" + lista + "]";
    }

    private void gerarRitual() {
        consumirPalavra("ritual");
        String nome = consumirPorTipo(TipoToken.IDENTIFICADOR).getToken();
        consumirSimbolo("(");
        List<String> parametros = new ArrayList<>();
        if (!verificaSimbolo(")")) {
            parametros.add(gerarParametro());
            while (verificaSimbolo(",")) {
                consumirSimbolo(",");
                parametros.add(gerarParametro());
            }
        }
        consumirSimbolo(")");

        escreverLinha("def " + nome + "(" + String.join(", ", parametros) + "):");
        nivelIndentacao++;
        List<String> usadas = new ArrayList<>();
        for (String g : globais) {
            if (!parametros.contains(g)) usadas.add(g);
        }
        if (!usadas.isEmpty()) {
            escreverLinha("global " + String.join(", ", usadas));
        }
        nivelIndentacao--;
        gerarCorpo("");
        escreverLinhaEmBranco();
    }

    private String gerarParametro() {
        if (verificaPalavra("const")) {
            consumirPalavra("const");
        }
        consumirTipo();
        if (verificaSimbolo("*")) {
            consumirSimbolo("*");
        }
        String nome = consumirPorTipo(TipoToken.IDENTIFICADOR).getToken();
        if (verificaSimbolo("[")) {
            consumirSimbolo("[");
            consumirSimbolo("]");
        }
        return nome;
    }

    private void gerarCorpo(String fim) {
        nivelIndentacao++;
        int antes = codigoPython.length();
        gerarComandosDoCorpo();
        if (!fim.isEmpty()) escreverLinha(fim);
        if (codigoPython.length() == antes) escreverLinha("pass");
        nivelIndentacao--;
    }

    private void gerarComandosDoCorpo() {
        if (verificaSimbolo("{")) {
            consumirSimbolo("{");
            while (!verificaSimbolo("}")) {
                gerarComando();
            }
            consumirSimbolo("}");
        } else {
            gerarComando();
        }
    }

    private void gerarComando() {
        if (ehTipo()) {
            gerarDeclaracaoVar();
        } else if (verificaChamada()) {
            String chamada = gerarChamada();
            consumirSimbolo(";");
            escreverLinha(chamada);
        } else if (verificaSimbolo("*") || verificaTipo(TipoToken.IDENTIFICADOR)) {
            String comando = gerarAtribuicaoOuIncremento();
            consumirSimbolo(";");
            escreverLinha(comando);
        } else if (verificaPalavra("speak")) {
            gerarSpeak();
        } else if (verificaPalavra("listen")) {
            gerarListen();
        } else if (verificaPalavra("return")) {
            gerarReturn();
        } else if (verificaPalavra("for")) {
            gerarFor();
        } else if (verificaPalavra("while")) {
            gerarWhile();
        } else if (verificaPalavra("do")) {
            gerarDoWhile();
        } else if (verificaPalavra("if")) {
            gerarIf("if ");
        } else if (verificaPalavra("switch")) {
            gerarSwitch();
        } else {
            throw new RuntimeException("Erro na Geração de Código [Linha " + tokenAtual().getLinha()
                    + ", Coluna " + tokenAtual().getColuna() + "]: Comando inválido '" + tokenAtual().getToken() + "'.");
        }
    }

    private String gerarAtribuicaoOuIncremento() {
        String alvo = gerarAlvo();
        if (verificaSimbolo("++")) {
            consumirSimbolo("++");
            return alvo + " += 1";
        }
        if (verificaSimbolo("--")) {
            consumirSimbolo("--");
            return alvo + " -= 1";
        }
        String op = consumirPorTipo(TipoToken.OPERADOR).getToken();
        String expr = gerarExpressao();
        return alvo + " " + op + " " + expr;
    }

    private String gerarAlvo() {
        while (verificaSimbolo("*")) {
            consumirSimbolo("*");
        }
        return gerarAcesso();
    }

    private String gerarAcesso() {
        StringBuilder sb = new StringBuilder(consumirPorTipo(TipoToken.IDENTIFICADOR).getToken());
        while (verificaSufixo()) {
            sb.append(gerarSufixo());
        }
        return sb.toString();
    }

    private String gerarSufixo() {
        if (verificaSimbolo("[")) {
            consumirSimbolo("[");
            String indice = gerarExpressao();
            consumirSimbolo("]");
            return "[" + indice + "]";
        }
        consumirSimbolo(".");
        return "." + consumirPorTipo(TipoToken.IDENTIFICADOR).getToken();
    }

    private void gerarSpeak() {
        consumirPalavra("speak");
        consumirSimbolo("(");
        inSpeak = true;
        String expr = gerarExpressao();
        inSpeak = false;
        consumirSimbolo(")");
        consumirSimbolo(";");
        escreverLinha("print(" + expr + ", end=\"\", flush=True)");
    }

    private void gerarListen() {
        consumirPalavra("listen");
        consumirSimbolo("(");
        String alvo = gerarAlvo();
        consumirSimbolo(")");
        consumirSimbolo(";");
        escreverLinha(alvo + " = ler()");
    }

    private void gerarReturn() {
        consumirPalavra("return");
        if (verificaTipo(TipoToken.PALAVRA_RESERVADA) && TipoPalavra.isTipo(tokenAtual().getToken())) {
            String tipo = consumirTipo();
            String expr = gerarExpressao();
            if (tipo.equals("real")) expr = "float(" + expr + ")";
            escreverLinha("return " + expr);
        } else {
            escreverLinha("return");
        }
        consumirSimbolo(";");
    }

    private void gerarFor() {
        consumirPalavra("for");
        consumirSimbolo("(");
        if (!verificaSimbolo(";")) {
            if (ehTipo()) {
                consumirTipo();
                if (verificaSimbolo("*")) consumirSimbolo("*");
                String nome = consumirPorTipo(TipoToken.IDENTIFICADOR).getToken();
                consumirSimbolo("=");
                escreverLinha(nome + " = " + gerarExpressao());
            } else {
                escreverLinha(gerarAtribuicaoOuIncremento());
            }
        }
        consumirSimbolo(";");
        String condicao = "True";
        if (!verificaSimbolo(";")) condicao = gerarExpressao();
        consumirSimbolo(";");
        String passo = "";
        if (!verificaSimbolo(")")) passo = gerarAtribuicaoOuIncremento();
        consumirSimbolo(")");

        escreverLinha("while " + condicao + ":");
        gerarCorpo(passo);
    }

    private void gerarWhile() {
        consumirPalavra("while");
        consumirSimbolo("(");
        String condicao = gerarExpressao();
        consumirSimbolo(")");
        escreverLinha("while " + condicao + ":");
        gerarCorpo("");
    }

    private void gerarDoWhile() {
        consumirPalavra("do");
        escreverLinha("while True:");
        nivelIndentacao++;
        gerarComandosDoCorpo();
        consumirPalavra("while");
        consumirSimbolo("(");
        String condicao = gerarExpressao();
        consumirSimbolo(")");
        consumirSimbolo(";");
        escreverLinha("if not (" + condicao + "):");
        nivelIndentacao++;
        escreverLinha("break");
        nivelIndentacao -= 2;
    }

    private void gerarIf(String palavraPython) {
        consumirPalavra("if");
        consumirSimbolo("(");
        String condicao = gerarExpressao();
        consumirSimbolo(")");
        escreverLinha(palavraPython + condicao + ":");
        gerarCorpo("");

        if (verificaPalavra("else")) {
            consumirPalavra("else");
            if (verificaPalavra("if")) {
                gerarIf("elif ");
            } else {
                escreverLinha("else:");
                gerarCorpo("");
            }
        }
    }

    private void gerarSwitch() {
        consumirPalavra("switch");
        consumirSimbolo("(");
        String expr = gerarExpressao();
        consumirSimbolo(")");
        consumirSimbolo("{");

        String var = "_sw" + (++contSwitch);
        escreverLinha(var + " = " + expr);
        boolean primeiro = true;
        while (verificaPalavra("case")) {
            consumirPalavra("case");
            consumirSimbolo("(");
            String literal = gerarLiteral();
            consumirSimbolo(")");
            escreverLinha((primeiro ? "if " : "elif ") + var + " == " + literal + ":");
            primeiro = false;
            gerarCorpo("");
        }
        if (verificaPalavra("default")) {
            consumirPalavra("default");
            escreverLinha(primeiro ? "if True:" : "else:");
            gerarCorpo("");
        }
        consumirSimbolo("}");
    }

    private String gerarExpressao() {
        StringBuilder sb = new StringBuilder(gerarTermoE());
        while (verificaSimbolo("||")) {
            consumirSimbolo("||");
            sb.append(" or ").append(gerarTermoE());
        }
        return sb.toString();
    }

    private String gerarTermoE() {
        StringBuilder sb = new StringBuilder(gerarComparacao());
        while (verificaSimbolo("&&")) {
            consumirSimbolo("&&");
            sb.append(" and ").append(gerarComparacao());
        }
        return sb.toString();
    }

    private String gerarComparacao() {
        String esquerda = gerarSoma();
        if (verificaOpRel()) {
            String op = consumirPorTipo(TipoToken.OPERADOR).getToken();
            return esquerda + " " + op + " " + gerarSoma();
        }
        return esquerda;
    }

    private String gerarSoma() {
        String esquerda = gerarProduto();
        while (verificaSimbolo("+") || verificaSimbolo("-")) {
            String op = consumirPorTipo(TipoToken.OPERADOR).getToken();
            String direita = gerarProduto();
            if (op.equals("+") && (ehTexto(esquerda) || ehTexto(direita))) {
                esquerda = comoTexto(esquerda) + " + " + comoTexto(direita);
            } else {
                esquerda = esquerda + " " + op + " " + direita;
            }
        }
        return esquerda;
    }

    private boolean ehTexto(String s) {
        return s.startsWith("\"") || s.startsWith("format(");
    }

    private String comoTexto(String s) {
        return ehTexto(s) ? s : "str(" + s + ")";
    }

    private String gerarProduto() {
        StringBuilder sb = new StringBuilder(gerarUnario());
        while (verificaSimbolo("*") || verificaSimbolo("/") || verificaSimbolo("%")) {
            String op = consumirPorTipo(TipoToken.OPERADOR).getToken();
            sb.append(" ").append(op).append(" ").append(gerarUnario());
        }
        return sb.toString();
    }

    private String gerarUnario() {
        if (verificaSimbolo("!")) {
            consumirSimbolo("!");
            return "(not " + gerarUnario() + ")";
        }
        if (verificaSimbolo("-")) {
            consumirSimbolo("-");
            return "(-" + gerarUnario() + ")";
        }
        if (verificaSimbolo("&") || verificaSimbolo("*")) {
            consumirPorTipo(TipoToken.OPERADOR);
            return gerarUnario();
        }
        return gerarFator();
    }

    private String gerarFator() {
        StringBuilder sb = new StringBuilder();
        if (verificaTipo(TipoToken.NUMERO) || verificaTipo(TipoToken.STRING)
                || verificaPalavra("True") || verificaPalavra("False")) {
            sb.append(tokens.get(pos++).getToken());
        } else if (verificaPalavra("NULL")) {
            consumirPalavra("NULL");
            sb.append("None");
        } else if (verificaChamada()) {
            sb.append(gerarChamada());
        } else if (verificaTipo(TipoToken.IDENTIFICADOR)) {
            sb.append(consumirPorTipo(TipoToken.IDENTIFICADOR).getToken());
        } else if (verificaSimbolo("(")) {
            consumirSimbolo("(");
            sb.append("(").append(gerarExpressao()).append(")");
            consumirSimbolo(")");
        } else {
            throw new RuntimeException("Erro na Geração de Código [Linha " + tokenAtual().getLinha()
                    + ", Coluna " + tokenAtual().getColuna() + "]: Fator inválido '" + tokenAtual().getToken() + "'.");
        }

        while (verificaSufixo()) {
            sb.append(gerarSufixo());
        }

        if (inSpeak && verificaSimbolo("{")) {
            consumirSimbolo("{");
            consumirSimbolo(":");
            consumirSimbolo(".");
            String casas = consumirPorTipo(TipoToken.NUMERO).getToken();
            consumirSimbolo("}");
            return "format(" + sb + ", \"." + casas + "f\")";
        }
        return sb.toString();
    }

    private String gerarChamada() {
        String nome = consumirPorTipo(TipoToken.IDENTIFICADOR).getToken();
        consumirSimbolo("(");
        List<String> args = new ArrayList<>();
        if (!verificaSimbolo(")")) {
            args.add(gerarExpressao());
            while (verificaSimbolo(",")) {
                consumirSimbolo(",");
                args.add(gerarExpressao());
            }
        }
        consumirSimbolo(")");
        return nome + "(" + String.join(", ", args) + ")";
    }
}