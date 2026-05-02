import java.io.StringReader;
import java_cup.runtime.Symbol;
import java.util.ArrayList;
import java.util.List;

public class AnalyzerService {

    public static String analizar(String entrada) {
        return ejecutar(entrada);
    }

    public static String validarEstructura(String entrada) {
        List<ErrorInfo> errores = validarTodosLosErrores(entrada);
        if (!errores.isEmpty()) return jsonErrors(errores);
        return jsonValidOnly();
    }

    public static String ejecutar(String entrada) {
        List<ErrorInfo> errores = validarTodosLosErrores(entrada);
        if (!errores.isEmpty()) return jsonErrors(errores);

        DatabaseService.ExecutionResult exec = DatabaseService.ejecutarScript(entrada);
        if (!exec.ok) {
            ErrorInfo e = new ErrorInfo();
            String msg = exec.message == null ? "Error del motor SQL." : exec.message;
            e.type = msg.toLowerCase().contains("sintáctico") ? "sintáctico" : "Motor SQL";
            e.line = 1;
            e.column = 1;
            e.errorChar = "SQL";
            e.message = msg;
            e.suggestion = "Revise la consulta, la tabla, las columnas o si el objeto ya existe.";
            List<ErrorInfo> lista = new ArrayList<>();
            lista.add(e);
            return jsonErrors(lista);
        }

        return jsonOk(exec);
    }

    /*
     * Antes el analizador se detenía en el primer error porque el Lexer/Parser
     * lanzan excepción al encontrar un problema. Para la Fase 2 necesitamos
     * visualizar varios errores, por eso aquí se divide el script por sentencias
     * y se analiza cada una de forma independiente. Así se acumulan errores sin
     * romper lo que ya funciona cuando el archivo es correcto.
     */
    private static List<ErrorInfo> validarTodosLosErrores(String entrada) {
        List<ErrorInfo> errores = new ArrayList<>();
        String texto = entrada == null ? "" : entrada;

        if (texto.trim().isEmpty()) {
            errores.add(buildSyntaxError(1, 1, "SQL", "Debe escribir una consulta SQL."));
            return errores;
        }

        // Detecta varios caracteres no permitidos en todo el archivo, no solo el primero.
        errores.addAll(detectarCaracteresInvalidos(texto));

        List<StatementInfo> sentencias = dividirSentencias(texto);
        for (StatementInfo st : sentencias) {
            if (st.text.trim().isEmpty()) continue;

            // Aunque una sentencia tenga errores léxicos, se intenta seguir validando
            // la parte sintáctica. Para eso se sustituyen los caracteres inválidos
            // por espacios y así el parser puede continuar con las demás sentencias.
            String sentenciaParaSintaxis = limpiarCaracteresInvalidos(st.text);

            ErrorInfo basico = validarSintaxisBasicaSentencia(sentenciaParaSintaxis, st.startLine, st.startColumn);
            if (basico != null) {
                errores.add(basico);
                continue;
            }

            ErrorInfo parserError = validarConParserSentencia(sentenciaParaSintaxis, st.startLine, st.startColumn);
            if (parserError != null) errores.add(parserError);
        }

        return errores;
    }

    private static List<ErrorInfo> detectarCaracteresInvalidos(String entrada) {
        List<ErrorInfo> errores = new ArrayList<>();
        boolean enSimple = false;
        boolean enDoble = false;
        int line = 1;
        int col = 0;

        for (int i = 0; i < entrada.length(); i++) {
            char c = entrada.charAt(i);
            col++;

            if (c == '\n') {
                line++;
                col = 0;
                continue;
            }

            if (c == '\'' && !enDoble) {
                if (i + 1 < entrada.length() && entrada.charAt(i + 1) == '\'') {
                    i++;
                    col++;
                } else {
                    enSimple = !enSimple;
                }
                continue;
            }

            if (c == '"' && !enSimple) {
                enDoble = !enDoble;
                continue;
            }

            if (enSimple || enDoble) continue;

            if (!esCaracterPermitido(c)) {
                ErrorInfo info = new ErrorInfo();
                info.type = "léxico";
                info.line = line;
                info.column = col;
                info.errorChar = String.valueOf(c);
                info.message = "Carácter no reconocido: '" + c + "'";
                info.suggestion = "Elimine o corrija el símbolo no permitido.";
                errores.add(info);
            }
        }
        return errores;
    }


    private static String limpiarCaracteresInvalidos(String entrada) {
        StringBuilder sb = new StringBuilder();
        boolean enSimple = false;
        boolean enDoble = false;

        for (int i = 0; i < entrada.length(); i++) {
            char c = entrada.charAt(i);

            if (c == '\'' && !enDoble) {
                if (i + 1 < entrada.length() && entrada.charAt(i + 1) == '\'') {
                    sb.append(c);
                    i++;
                    sb.append(entrada.charAt(i));
                    continue;
                } else {
                    enSimple = !enSimple;
                    sb.append(c);
                    continue;
                }
            }

            if (c == '"' && !enSimple) {
                enDoble = !enDoble;
                sb.append(c);
                continue;
            }

            if (!enSimple && !enDoble && !esCaracterPermitido(c)) {
                sb.append(' ');
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    private static boolean esCaracterPermitido(char c) {
        if (Character.isLetterOrDigit(c)) return true;
        if (Character.isWhitespace(c)) return true;
        String permitidos = "_#$[](),;.*=<>!+-/\\'\"";
        return permitidos.indexOf(c) >= 0;
    }

    private static List<StatementInfo> dividirSentencias(String entrada) {
        List<StatementInfo> lista = new ArrayList<>();
        StringBuilder actual = new StringBuilder();
        boolean enSimple = false;
        boolean enDoble = false;
        int line = 1;
        int col = 0;
        int startLine = 1;
        int startColumn = 1;
        boolean tieneContenido = false;

        for (int i = 0; i < entrada.length(); i++) {
            char c = entrada.charAt(i);
            col++;

            if (!tieneContenido && !Character.isWhitespace(c)) {
                startLine = line;
                startColumn = col;
                tieneContenido = true;
            }

            actual.append(c);

            if (c == '\'' && !enDoble) {
                if (i + 1 < entrada.length() && entrada.charAt(i + 1) == '\'') {
                    i++;
                    col++;
                    actual.append(entrada.charAt(i));
                } else {
                    enSimple = !enSimple;
                }
            } else if (c == '"' && !enSimple) {
                enDoble = !enDoble;
            }

            if (c == ';' && !enSimple && !enDoble) {
                StatementInfo st = new StatementInfo();
                st.text = actual.toString();
                st.startLine = startLine;
                st.startColumn = startColumn;
                st.endLine = line;
                lista.add(st);
                actual.setLength(0);
                tieneContenido = false;
            }

            if (c == '\n') {
                line++;
                col = 0;
            }
        }

        if (actual.toString().trim().length() > 0) {
            StatementInfo st = new StatementInfo();
            st.text = actual.toString();
            st.startLine = startLine;
            st.startColumn = startColumn;
            st.endLine = line;
            lista.add(st);
        }

        return lista;
    }

    private static ErrorInfo validarConParserSentencia(String sentencia, int startLine, int startColumn) {
        try {
            Lexer lexer = new Lexer(new StringReader(sentencia));
            parser p = new parser(lexer);
            p.parse();
            return null;
        } catch (Exception e) {
            String msg = e.getMessage() == null ? "Error sintáctico." : e.getMessage();
            int relLine = extractNumber(msg, "línea\\s+(\\d+)");
            int relColumn = extractNumber(msg, "columna\\s+(\\d+)");
            if (relLine <= 0) relLine = 1;
            if (relColumn <= 0) relColumn = 1;

            ErrorInfo info = new ErrorInfo();
            info.type = "sintáctico";
            info.line = startLine + relLine - 1;
            info.column = relLine == 1 ? startColumn + relColumn - 1 : relColumn;
            info.errorChar = obtenerCaracterEnPosicion(sentencia, relLine, relColumn);
            if (info.errorChar == null || info.errorChar.trim().isEmpty()) info.errorChar = "SQL";
            info.message = "Error sintáctico en línea " + info.line + ", columna " + info.column;
            info.suggestion = "Revise el orden de palabras SQL, comas, paréntesis, nombres de tablas o punto y coma.";
            return info;
        }
    }

    private static ErrorInfo validarSintaxisBasicaSentencia(String sentencia, int startLine, int startColumn) {
        String texto = sentencia.trim();
        if (!texto.endsWith(";")) {
            int[] pos = posicionFinal(sentencia, startLine, startColumn);
            return buildSyntaxError(pos[0], pos[1], ";", "Falta punto y coma (;) al final de la sentencia.");
        }

        int balance = 0;
        boolean enSimple = false;
        boolean enDoble = false;
        int line = startLine;
        int col = startColumn - 1;

        for (int i = 0; i < sentencia.length(); i++) {
            char c = sentencia.charAt(i);
            col++;
            if (c == '\n') { line++; col = 0; continue; }

            if (c == '\'' && !enDoble) {
                if (i + 1 < sentencia.length() && sentencia.charAt(i + 1) == '\'') {
                    i++; col++;
                } else {
                    enSimple = !enSimple;
                }
            }
            if (c == '"' && !enSimple) enDoble = !enDoble;

            if (!enSimple && !enDoble) {
                if (c == '(') balance++;
                if (c == ')') balance--;
                if (balance < 0) return buildSyntaxError(line, col, ")", "Hay un paréntesis de cierre inesperado.");
            }
        }

        if (enSimple) return buildSyntaxError(line, col, "'", "Falta cerrar una cadena de texto con comilla simple.");
        if (enDoble) return buildSyntaxError(line, col, "\"", "Falta cerrar una cadena de texto con comilla doble.");
        if (balance > 0) return buildSyntaxError(line, col, ")", "Falta cerrar uno o más paréntesis.");
        return null;
    }

    private static int[] posicionFinal(String texto, int startLine, int startColumn) {
        int line = startLine;
        int col = startColumn;
        for (int i = 0; i < texto.length(); i++) {
            char c = texto.charAt(i);
            if (c == '\n') { line++; col = 1; }
            else col++;
        }
        return new int[]{line, col};
    }

    private static String obtenerCaracterEnPosicion(String texto, int linea, int columna) {
        int l = 1;
        int c = 0;
        for (int i = 0; i < texto.length(); i++) {
            char ch = texto.charAt(i);
            c++;
            if (l == linea && c == columna) return String.valueOf(ch);
            if (ch == '\n') { l++; c = 0; }
        }
        return "SQL";
    }

    private static String jsonValidOnly() {
        return "{\"ok\":true," +
            "\"validated\":true," +
            "\"type\":\"válido\"," +
            "\"line\":0," +
            "\"column\":0," +
            "\"errorChar\":\"\"," +
            "\"message\":\"Estructura válida\"," +
            "\"suggestion\":\"Puede ejecutar la consulta.\"," +
            "\"errors\":[],\"messages\":[],\"tables\":[]}";
    }

    private static String jsonOk(DatabaseService.ExecutionResult exec) {
        StringBuilder json = new StringBuilder();
        json.append("{");
        json.append("\"ok\":true,");
        json.append("\"type\":\"válido\",");
        json.append("\"line\":0,");
        json.append("\"column\":0,");
        json.append("\"errorChar\":\"\",");
        json.append("\"message\":\"").append(escapeJson(exec.message)).append("\",");
        json.append("\"suggestion\":\"La consulta fue válida y se ejecutó en el motor simulado.\",");
        json.append("\"errors\":[],");

        json.append("\"messages\":[");
        for (int i = 0; i < exec.messages.size(); i++) {
            json.append("\"").append(escapeJson(exec.messages.get(i))).append("\"");
            if (i < exec.messages.size() - 1) json.append(",");
        }
        json.append("],");

        json.append("\"tables\":[");
        for (int t = 0; t < exec.tables.size(); t++) {
            DatabaseService.QueryTable table = exec.tables.get(t);
            json.append("{");
            json.append("\"statement\":\"").append(escapeJson(table.statement)).append("\",");
            json.append("\"columns\":[");
            for (int c = 0; c < table.columns.size(); c++) {
                json.append("\"").append(escapeJson(table.columns.get(c))).append("\"");
                if (c < table.columns.size() - 1) json.append(",");
            }
            json.append("],\"rows\":[");
            for (int r = 0; r < table.rows.size(); r++) {
                json.append("[");
                for (int c = 0; c < table.rows.get(r).size(); c++) {
                    json.append("\"").append(escapeJson(table.rows.get(r).get(c))).append("\"");
                    if (c < table.rows.get(r).size() - 1) json.append(",");
                }
                json.append("]");
                if (r < exec.tables.size() - 1) json.append("");
                if (r < table.rows.size() - 1) json.append(",");
            }
            json.append("]}");
            if (t < exec.tables.size() - 1) json.append(",");
        }
        json.append("]");
        json.append("}");
        return json.toString();
    }

    private static String jsonErrors(List<ErrorInfo> errores) {
        StringBuilder json = new StringBuilder();
        ErrorInfo primero = errores.get(0);
        json.append("{");
        json.append("\"ok\":false,");
        json.append("\"type\":\"").append(escapeJson(primero.type)).append("\",");
        json.append("\"line\":").append(primero.line).append(",");
        json.append("\"column\":").append(primero.column).append(",");
        json.append("\"errorChar\":\"").append(escapeJson(primero.errorChar)).append("\",");
        json.append("\"message\":\"Se encontraron ").append(errores.size()).append(" error(es).\",");
        json.append("\"suggestion\":\"Revise los errores listados en la tabla.\",");
        json.append("\"errors\":[");
        for (int i = 0; i < errores.size(); i++) {
            ErrorInfo e = errores.get(i);
            json.append("{");
            json.append("\"type\":\"").append(escapeJson(e.type)).append("\",");
            json.append("\"line\":").append(e.line).append(",");
            json.append("\"column\":").append(e.column).append(",");
            json.append("\"errorChar\":\"").append(escapeJson(e.errorChar)).append("\",");
            json.append("\"message\":\"").append(escapeJson(e.message)).append("\",");
            json.append("\"suggestion\":\"").append(escapeJson(e.suggestion)).append("\"");
            json.append("}");
            if (i < errores.size() - 1) json.append(",");
        }
        json.append("]}");
        return json.toString();
    }

    private static ErrorInfo buildSyntaxError(int line, int column, String errorChar, String suggestion) {
        ErrorInfo info = new ErrorInfo();
        info.type = "sintáctico";
        info.line = line;
        info.column = column;
        info.errorChar = errorChar;
        info.message = "Error sintáctico en la sentencia.";
        info.suggestion = suggestion;
        return info;
    }

    private static int extractNumber(String text, String regex) {
        java.util.regex.Pattern pattern = java.util.regex.Pattern.compile(regex, java.util.regex.Pattern.CASE_INSENSITIVE);
        java.util.regex.Matcher matcher = pattern.matcher(text);
        if (matcher.find()) return Integer.parseInt(matcher.group(1));
        return 0;
    }

    private static String escapeJson(String text) {
        if (text == null) return "";
        return text.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n").replace("\r", "");
    }

    private static class StatementInfo {
        String text;
        int startLine;
        int startColumn;
        int endLine;
    }

    private static class ErrorInfo {
        String type;
        int line;
        int column;
        String errorChar;
        String message;
        String suggestion;
    }
}
