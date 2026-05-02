import java.util.*;
import java.util.regex.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;

public class DatabaseService {
    private static final Map<String, Database> DATABASES = new LinkedHashMap<>();
    private static final String STORAGE_DIR = "BasesDeDatos";
    private static String currentDatabase = "academia";
    private static boolean datosInicializados = false;

    private static void inicializarDatosSiEsNecesario() {
        if (!datosInicializados) {
            cargarDatosIniciales();
            datosInicializados = true;
        }
    }

    public static ExecutionResult ejecutarScript(String script) {
        inicializarDatosSiEsNecesario();

        ExecutionResult result = new ExecutionResult();
        List<String> sentencias = dividirSentencias(script);

        if (sentencias.isEmpty()) {
            result.ok = false;
            result.message = "No hay sentencias SQL para ejecutar.";
            return result;
        }

        try {
            for (String sentencia : sentencias) {
                String sql = limpiarSentencia(sentencia);
                if (sql.isEmpty()) continue;
                ejecutarUna(sql, result);
            }
            result.ok = true;
            if (result.message == null || result.message.isEmpty()) {
                result.message = "Query Ejecutada Correctamente";
            }
            return result;
        } catch (RuntimeException e) {
            result.ok = false;
            result.message = e.getMessage();
            return result;
        }
    }

    private static String normalizarEspacios(String s) {
    s = s.replace("\r", " ")
         .replace("\n", " ")
         .replace("\t", " ");

    s = s.replaceAll("(?i)(\\S)(FROM)", "$1 FROM");
    s = s.replaceAll("(?i)(\\S)(JOIN)", "$1 JOIN");
    s = s.replaceAll("(?i)(\\S)(WHERE)", "$1 WHERE");
    s = s.replaceAll("(?i)(\\S)(GROUP\\s+BY)", "$1 GROUP BY");
    s = s.replaceAll("(?i)(\\S)(ORDER\\s+BY)", "$1 ORDER BY");

    return s.replaceAll("\\s+", " ").trim();
}

    private static void ejecutarUna(String sql, ExecutionResult result) {
        String lower = sql.toLowerCase(Locale.ROOT).trim();

        if (lower.startsWith("use ")) {
            String dbName = limpiarIdent(sql.substring(4).trim());
            DATABASES.putIfAbsent(dbName.toLowerCase(Locale.ROOT), new Database(dbName));
            currentDatabase = dbName.toLowerCase(Locale.ROOT);
            guardarBaseDatos(dbActual());
            result.messages.add("Base de datos seleccionada: " + dbName);
            result.message = "Base de datos seleccionada correctamente.";
            return;
        }

        if (lower.startsWith("create database ")) {
            String dbName = limpiarIdent(sql.substring("create database".length()).trim());
            String key = dbName.toLowerCase(Locale.ROOT);
            if (DATABASES.containsKey(key)) {
                throw new RuntimeException("La base de datos '" + dbName + "' ya existe. No se permite duplicarla.");
            }
            DATABASES.put(key, new Database(dbName));
            guardarBaseDatos(DATABASES.get(key));
            result.messages.add("Base de datos creada: " + dbName);
            result.message = "Base de datos creada correctamente.";
            return;
        }

        if (lower.startsWith("create table ")) {
            crearTabla(sql, result);
            return;
        }

        if (lower.startsWith("insert into ")) {
            insertar(sql, result);
            return;
        }

        if (lower.startsWith("select ")) {
            QueryTable table = seleccionar(sql);
            table.statement = sql;
            result.tables.add(table);
            result.message = "Query Ejecutada Correctamente";
            return;
        }

        if (lower.startsWith("update ")) {
            actualizar(sql, result);
            return;
        }

        if (lower.startsWith("delete ")) {
            eliminar(sql, result);
            return;
        }

        result.messages.add("Sentencia validada correctamente.");
        result.message = "Sentencia validada correctamente.";
    }

    private static void crearTabla(String sql, ExecutionResult result) {
        Matcher m = Pattern.compile("(?is)^create\\s+table\\s+([a-zA-Z_][a-zA-Z0-9_]*)\\s*\\((.*)\\)$").matcher(sql.trim());
        if (!m.find()) throw new RuntimeException("No se pudo interpretar el CREATE TABLE.");
        String tableName = limpiarIdent(m.group(1));
        Database db = dbActual();
        if (db.tables.containsKey(tableName.toLowerCase(Locale.ROOT))) {
            throw new RuntimeException("La tabla '" + tableName + "' ya existe. No se permite duplicarla.");
        }
        Table t = new Table(tableName);
        for (String def : separarPorComas(m.group(2))) {
            String[] parts = def.trim().split("\\s+");
            if (parts.length > 0 && !parts[0].isEmpty()) t.columns.add(limpiarIdent(parts[0]));
        }
        db.tables.put(tableName.toLowerCase(Locale.ROOT), t);
        guardarTabla(db, t);
        result.messages.add("Tabla creada: " + tableName);
        result.message = "Tabla creada correctamente.";
    }

    private static void insertar(String sql, ExecutionResult result) {
        Matcher m = Pattern.compile("(?is)^insert\\s+into\\s+([a-zA-Z_][a-zA-Z0-9_]*)(?:\\s*\\((.*?)\\))?\\s+values\\s*\\((.*)\\)$").matcher(sql.trim());
        if (!m.find()) throw new RuntimeException("No se pudo interpretar el INSERT.");
        String tableName = limpiarIdent(m.group(1));
        Table t = obtenerTabla(tableName);
        List<String> cols = new ArrayList<>();
        if (m.group(2) != null) {
            for (String c : separarPorComas(m.group(2))) cols.add(limpiarIdent(c.trim()));
        } else {
            cols.addAll(t.columns);
        }
        List<String> vals = separarPorComas(m.group(3));
        if (cols.size() != vals.size()) throw new RuntimeException("La cantidad de columnas no coincide con la cantidad de valores.");
        Map<String, String> row = new LinkedHashMap<>();
        for (String c : t.columns) row.put(c, "NULL");
        for (int i = 0; i < cols.size(); i++) row.put(cols.get(i), limpiarValor(vals.get(i)));
        validarDuplicado(t, row);
        t.rows.add(row);
        guardarTabla(dbActual(), t);
        result.messages.add("Registro insertado en " + tableName);
        result.message = "Consulta ejecutada correctamente. Filas afectadas: 1";
    }


    private static void actualizar(String sql, ExecutionResult result) {
        Matcher m = Pattern.compile("(?is)^update\\s+([a-zA-Z_][a-zA-Z0-9_]*)\\s+set\\s+(.*?)(?:\\s+where\\s+(.+))?$").matcher(sql.trim());
        if (!m.find()) throw new RuntimeException("Error sintáctico: no se pudo interpretar el UPDATE.");

        String tableName = limpiarIdent(m.group(1));
        Table t = obtenerTabla(tableName);
        String asignaciones = m.group(2).trim();
        String where = m.group(3) == null ? null : m.group(3).trim();

        Map<String, String> nuevosValores = new LinkedHashMap<>();
        for (String asig : separarPorComas(asignaciones)) {
            String[] parts = asig.split("=", 2);
            if (parts.length != 2) throw new RuntimeException("Error sintáctico: asignación inválida en UPDATE.");
            String col = limpiarIdent(parts[0].trim());
            if (!t.columns.contains(col)) throw new RuntimeException("La columna '" + col + "' no existe en la tabla '" + tableName + "'.");
            nuevosValores.put(col, limpiarValor(parts[1].trim()));
        }

        int count = 0;
        for (Map<String, String> row : t.rows) {
            if (where == null || cumpleWhereSimple(row, where)) {
                for (Map.Entry<String, String> e : nuevosValores.entrySet()) row.put(e.getKey(), e.getValue());
                count++;
            }
        }

        guardarTabla(dbActual(), t);
        result.messages.add("UPDATE ejecutado en " + tableName + ". Filas afectadas: " + count);
        result.message = "Consulta ejecutada correctamente. Filas afectadas: " + count;
    }

    private static void eliminar(String sql, ExecutionResult result) {
        Matcher m = Pattern.compile("(?is)^delete\\s+from\\s+([a-zA-Z_][a-zA-Z0-9_]*)(?:\\s+where\\s+(.+))?$").matcher(sql.trim());
        if (!m.find()) throw new RuntimeException("Error sintáctico: no se pudo interpretar el DELETE.");

        String tableName = limpiarIdent(m.group(1));
        Table t = obtenerTabla(tableName);
        String where = m.group(2) == null ? null : m.group(2).trim();
        int before = t.rows.size();

        if (where == null) t.rows.clear();
        else t.rows.removeIf(row -> cumpleWhereSimple(row, where));

        int count = before - t.rows.size();
        guardarTabla(dbActual(), t);
        result.messages.add("DELETE ejecutado en " + tableName + ". Filas afectadas: " + count);
        result.message = "Consulta ejecutada correctamente. Filas afectadas: " + count;
    }

    private static boolean cumpleWhereSimple(Map<String, String> row, String where) {
        Matcher m = Pattern.compile("(?is)^([a-zA-Z_][a-zA-Z0-9_]*(?:\\.[a-zA-Z_][a-zA-Z0-9_]*)?)\\s*(=|>=|<=|<>|!=|>|<)\\s*(\\\"[^\\\"]*\\\"|'[^']*'|[^\\s]+)$").matcher(where.trim());
        if (!m.find()) throw new RuntimeException("Error sintáctico: condición WHERE inválida.");
        return comparar(valorCol(row, m.group(1)), m.group(2), limpiarValor(m.group(3)));
    }

    private static QueryTable seleccionar(String sqlOriginal) {
        String sql = sqlOriginal.trim();
        QueryParts qp = parseSelect(sql);
        Table base = obtenerTabla(qp.tableName);
        List<Map<String, String>> rows;

        if (qp.joinTable != null) {
            rows = ejecutarJoin(qp, base, obtenerTabla(qp.joinTable));
        } else {
            rows = prepararFilasSimples(base, qp.alias);
        }

        if (qp.whereColumn != null) {
            rows = filtrar(rows, qp.whereColumn, qp.whereOp, qp.whereValue);
        }

        if (qp.groupBy != null) {
            return ejecutarGroupBy(qp, rows);
        }

        if (esAgregacionSimple(qp.selectPart)) {
            return ejecutarAgregacionSimple(qp, rows);
        }

        if (qp.top > 0 && rows.size() > qp.top) {
            rows = new ArrayList<>(rows.subList(0, qp.top));
        }

        return proyectar(qp, rows, base);
    }

    private static QueryParts parseSelect(String sql) {
    String sinPunto = normalizarEspacios(quitarPuntoFinal(sql));

    Matcher m = Pattern.compile(
        "(?is)^select\\s+(.*?)\\s+from\\s+([a-zA-Z_][a-zA-Z0-9_]*)(?:\\s+([a-zA-Z_][a-zA-Z0-9_]*))?(.*)$"
    ).matcher(sinPunto);

    if (!m.find()) {
        throw new RuntimeException("No se pudo interpretar el SELECT: " + sinPunto);
    }

    QueryParts qp = new QueryParts();
    qp.selectPart = m.group(1).trim();
    qp.tableName = limpiarIdent(m.group(2));

    qp.alias = m.group(3) != null && !esPalabraReservada(m.group(3))
            ? limpiarIdent(m.group(3))
            : qp.tableName;

    String resto = m.group(4) == null ? "" : m.group(4).trim();

    if (m.group(3) != null && esPalabraReservada(m.group(3))) {
        resto = m.group(3) + " " + resto;
    }

    Matcher topM = Pattern.compile("(?is)^top\\s+(\\d+)\\s+(.*)$").matcher(qp.selectPart);
    if (topM.find()) {
        qp.top = Integer.parseInt(topM.group(1));
        qp.selectPart = topM.group(2).trim();
    }

    Matcher joinM = Pattern.compile(
        "(?is)^join\\s+([a-zA-Z_][a-zA-Z0-9_]*)(?:\\s+([a-zA-Z_][a-zA-Z0-9_]*))?\\s+on\\s*\\(?\\s*([a-zA-Z_][a-zA-Z0-9_]*(?:\\.[a-zA-Z_][a-zA-Z0-9_]*)?)\\s*=\\s*([a-zA-Z_][a-zA-Z0-9_]*(?:\\.[a-zA-Z_][a-zA-Z0-9_]*)?)\\s*\\)?(.*)$"
    ).matcher(resto);

    if (joinM.find()) {
        qp.joinTable = limpiarIdent(joinM.group(1));
        qp.joinAlias = joinM.group(2) != null && !esPalabraReservada(joinM.group(2))
                ? limpiarIdent(joinM.group(2))
                : qp.joinTable;

        qp.joinLeft = joinM.group(3).trim();
        qp.joinRight = joinM.group(4).trim();
        resto = joinM.group(5) == null ? "" : joinM.group(5).trim();
    }

    Matcher whereM = Pattern.compile(
        "(?is).*?where\\s+([a-zA-Z_][a-zA-Z0-9_]*(?:\\.[a-zA-Z_][a-zA-Z0-9_]*)?)\\s*(=|>=|<=|<>|!=|>|<)\\s*(\"[^\"]*\"|'[^']*'|[^\\s]+)"
    ).matcher(resto);

    if (whereM.find()) {
        qp.whereColumn = whereM.group(1).trim();
        qp.whereOp = whereM.group(2).trim();
        qp.whereValue = limpiarValor(whereM.group(3).trim());
    }

    Matcher groupM = Pattern.compile(
        "(?is).*?group\\s+by\\s+([a-zA-Z_][a-zA-Z0-9_]*(?:\\.[a-zA-Z_][a-zA-Z0-9_]*)?)"
    ).matcher(resto);

    if (groupM.find()) {
        qp.groupBy = groupM.group(1).trim();
    }

    return qp;
}

    private static List<Map<String, String>> prepararFilasSimples(Table t, String alias) {
        List<Map<String, String>> out = new ArrayList<>();
        for (Map<String, String> r : t.rows) {
            Map<String, String> nr = new LinkedHashMap<>();
            for (String c : t.columns) {
                String v = r.get(c);
                nr.put(c, v);
                nr.put(t.name + "." + c, v);
                nr.put(alias + "." + c, v);
            }
            out.add(nr);
        }
        return out;
    }

    private static List<Map<String, String>> ejecutarJoin(QueryParts qp, Table a, Table b) {
        List<Map<String, String>> out = new ArrayList<>();
        for (Map<String, String> ra : a.rows) {
            for (Map<String, String> rb : b.rows) {
                Map<String, String> nr = new LinkedHashMap<>();
                for (String c : a.columns) {
                    nr.put(qp.alias + "." + c, ra.get(c));
                    nr.put(a.name + "." + c, ra.get(c));
                    if (!nr.containsKey(c)) nr.put(c, ra.get(c));
                }
                for (String c : b.columns) {
                    nr.put(qp.joinAlias + "." + c, rb.get(c));
                    nr.put(b.name + "." + c, rb.get(c));
                    if (!nr.containsKey(c)) nr.put(c, rb.get(c));
                }
                if (Objects.equals(valorCol(nr, qp.joinLeft), valorCol(nr, qp.joinRight))) out.add(nr);
            }
        }
        return out;
    }

    private static List<Map<String, String>> filtrar(List<Map<String, String>> rows, String col, String op, String val) {
        List<Map<String, String>> out = new ArrayList<>();
        for (Map<String, String> r : rows) {
            String actual = valorCol(r, col);
            if (comparar(actual, op, val)) out.add(r);
        }
        return out;
    }

    private static QueryTable proyectar(QueryParts qp, List<Map<String, String>> rows, Table base) {
        QueryTable qt = new QueryTable();
        List<String> cols = new ArrayList<>();
        if (qp.selectPart.equals("*")) cols.addAll(base.columns);
        else for (String c : separarPorComas(qp.selectPart)) cols.add(c.trim());
        qt.columns.addAll(cols);
        for (Map<String, String> r : rows) {
            List<String> row = new ArrayList<>();
            for (String c : cols) row.add(valorCol(r, c));
            qt.rows.add(row);
        }
        return qt;
    }

    private static QueryTable ejecutarAgregacionSimple(QueryParts qp, List<Map<String, String>> rows) {
        QueryTable qt = new QueryTable();
        String expr = qp.selectPart.trim();
        qt.columns.add(expr);
        qt.rows.add(Arrays.asList(calcularAgregado(expr, rows)));
        return qt;
    }

    private static QueryTable ejecutarGroupBy(QueryParts qp, List<Map<String, String>> rows) {
        QueryTable qt = new QueryTable();
        List<String> selects = separarPorComas(qp.selectPart);
        for (String s : selects) qt.columns.add(s.trim());
        Map<String, List<Map<String, String>>> grupos = new LinkedHashMap<>();
        for (Map<String, String> r : rows) {
            String key = valorCol(r, qp.groupBy);
            grupos.computeIfAbsent(key, k -> new ArrayList<>()).add(r);
        }
        for (Map.Entry<String, List<Map<String, String>>> e : grupos.entrySet()) {
            List<String> row = new ArrayList<>();
            for (String s : selects) {
                s = s.trim();
                if (esAgregacionSimple(s)) row.add(calcularAgregado(s, e.getValue()));
                else row.add(valorCol(e.getValue().get(0), s));
            }
            qt.rows.add(row);
        }
        return qt;
    }

    private static String calcularAgregado(String expr, List<Map<String, String>> rows) {
        Matcher m = Pattern.compile("(?is)^(count|conteo|sum|avg)\\s*\\((\\*|[a-zA-Z_][a-zA-Z0-9_]*(?:\\.[a-zA-Z_][a-zA-Z0-9_]*)?)\\)$").matcher(expr.trim());
        if (!m.find()) throw new RuntimeException("Agregación no reconocida: " + expr);
        String fn = m.group(1).toLowerCase(Locale.ROOT);
        String col = m.group(2);
        if (fn.equals("count") || fn.equals("conteo")) return String.valueOf(rows.size());
        double total = 0;
        int count = 0;
        for (Map<String, String> r : rows) {
            String v = valorCol(r, col);
            if (esNumero(v)) { total += Double.parseDouble(v); count++; }
        }
        if (fn.equals("sum")) return formatearNumero(total);
        if (count == 0) return "0";
        return formatearNumero(total / count);
    }

    private static boolean esAgregacionSimple(String expr) {
        return Pattern.compile("(?is)^\\s*(count|conteo|sum|avg)\\s*\\(").matcher(expr.trim()).find();
    }

    private static boolean comparar(String a, String op, String b) {
        if (a == null) return false;
        if (esNumero(a) && esNumero(b)) {
            double x = Double.parseDouble(a), y = Double.parseDouble(b);
            switch (op) {
                case "=": return x == y;
                case ">": return x > y;
                case "<": return x < y;
                case ">=": return x >= y;
                case "<=": return x <= y;
                case "!=": case "<>": return x != y;
            }
        }
        int cmp = a.compareToIgnoreCase(b);
        switch (op) {
            case "=": return a.equalsIgnoreCase(b);
            case "!=": case "<>": return !a.equalsIgnoreCase(b);
            case ">": return cmp > 0;
            case "<": return cmp < 0;
            case ">=": return cmp >= 0;
            case "<=": return cmp <= 0;
        }
        return false;
    }

    private static String valorCol(Map<String, String> row, String col) {
        col = limpiarIdent(col.trim());
        if (row.containsKey(col)) return row.get(col);
        for (String k : row.keySet()) {
            if (k.equalsIgnoreCase(col) || k.toLowerCase(Locale.ROOT).endsWith("." + col.toLowerCase(Locale.ROOT))) return row.get(k);
        }
        return "NULL";
    }

    private static void validarDuplicado(Table t, Map<String, String> nueva) {
        if (t.columns.isEmpty()) return;
        String pk = t.columns.get(0);
        for (Map<String, String> r : t.rows) {
            if (Objects.equals(r.get(pk), nueva.get(pk))) {
                throw new RuntimeException("No se permitió duplicar el valor de la columna principal '" + pk + "'.");
            }
        }
    }

    private static Table obtenerTabla(String name) {
        Table t = dbActual().tables.get(name.toLowerCase(Locale.ROOT));
        if (t == null) throw new RuntimeException("La tabla '" + name + "' no existe en la base de datos '" + currentDatabase + "'.");
        return t;
    }

    private static Database dbActual() {
        return DATABASES.computeIfAbsent(currentDatabase.toLowerCase(Locale.ROOT), k -> new Database(currentDatabase));
    }

    private static void cargarDatosIniciales() {
        DATABASES.clear();
        currentDatabase = "academia";
        Database academia = new Database("academia");
        DATABASES.put("academia", academia);

        agregarTabla(academia, "alumno", Arrays.asList("alum_dpi_id", "nombre", "direccion", "telefono", "edad", "trabajo"), new String[][]{
            {"1","Juan","Zona1","1111","20","Si"}, {"2","Jose","Zona2","2222","21","No"},
            {"3","Eric","Zona3","3333","22","Si"}, {"4","Ana","Zona4","4444","19","No"},
            {"5","Luis","Zona5","5555","23","Si"}, {"6","Karla","Zona6","6666","20","No"},
            {"7","Mario","Zona7","7777","24","Si"}, {"8","Dani","Zona8","8888","22","No"},
            {"9","Sofi","Zona9","9999","21","Si"}, {"10","Pablo","Zona10","1010","25","No"},
            {"11","Rosa","Zona11","1110","20","Si"}, {"12","Leo","Zona12","1212","22","No"},
            {"13","Tito","Zona13","1313","23","Si"}, {"14","Mia","Zona14","1414","19","No"},
            {"15","Nico","Zona15","1515","21","Si"}, {"16","Luz","Zona16","1616","20","No"},
            {"17","Omar","Zona17","1717","22","Si"}, {"18","Gina","Zona18","1818","23","No"},
            {"19","Raul","Zona19","1919","24","Si"}, {"20","Ely","Zona20","2020","20","No"}
        });

        agregarTabla(academia, "profesor", Arrays.asList("profesor_id", "nombre", "especialidad"), new String[][]{
            {"1","Carlos","SQL"}, {"2","Maria","Redes"}, {"3","Pedro","Java"}, {"4","Lucia","Web"}
        });

        agregarTabla(academia, "curso", Arrays.asList("curso_id", "titulo", "programa", "duracion_horas"), new String[][]{
            {"1","Bases de Datos","Sistemas","45"}, {"2","Programacion","Sistemas","60"},
            {"3","Redes","Telecom","40"}, {"4","Compiladores","Sistemas","50"}, {"5","Estadistica","Ciencias","35"}
        });

        agregarTabla(academia, "ed_curso", Arrays.asList("ed_curso_id", "curso_id", "profesor_id", "anio"), new String[][]{
            {"1","1","1","2026"}, {"2","2","3","2026"}, {"3","3","2","2026"}, {"4","4","4","2026"}
        });

        agregarTabla(academia, "inscripcion", Arrays.asList("inscripcion_id", "alum_dpi_id", "ed_curso_id", "nota"), new String[][]{
            {"1","1","1","90"}, {"2","2","1","75"}, {"3","3","2","82"}, {"4","4","2","70"},
            {"5","5","3","88"}, {"6","6","3","95"}, {"7","7","4","60"}, {"8","8","4","84"},
            {"9","9","1","91"}, {"10","10","2","77"}
        });

        agregarTabla(academia, "empresa", Arrays.asList("nit", "nombre", "direccion"), new String[][]{
            {"100","Banco Uno","Zona1"}, {"200","Tech GT","Zona10"}, {"300","Comercial SA","Zona4"}
        });

        agregarTabla(academia, "lugar_trabajo", Arrays.asList("lugar_id", "alum_dpi_id", "nit", "puesto"), new String[][]{
            {"1","1","100","Cajero"}, {"2","3","200","Soporte"}, {"3","5","200","Analista"},
            {"4","7","300","Ventas"}, {"5","9","100","Asistente"}, {"6","11","200","Desarrollador"}
        });

        guardarTodo();
    }

    private static void agregarTabla(Database db, String name, List<String> cols, String[][] data) {
        Table t = new Table(name);
        t.columns.addAll(cols);
        for (String[] rowData : data) {
            Map<String, String> row = new LinkedHashMap<>();
            for (int i = 0; i < cols.size(); i++) row.put(cols.get(i), i < rowData.length ? rowData[i] : "NULL");
            t.rows.add(row);
        }
        db.tables.put(name.toLowerCase(Locale.ROOT), t);
    }

    private static void guardarTodo() {
        for (Database db : DATABASES.values()) {
            guardarBaseDatos(db);
        }
    }

    private static void guardarBaseDatos(Database db) {
        try {
            Files.createDirectories(rutaBaseDatos(db.name));
            for (Table table : db.tables.values()) {
                guardarTabla(db, table);
            }
        } catch (IOException e) {
            throw new RuntimeException("No se pudo crear la carpeta de la base de datos '" + db.name + "': " + e.getMessage());
        }
    }

    private static void guardarTabla(Database db, Table table) {
        try {
            Files.createDirectories(rutaBaseDatos(db.name));
            Path archivo = rutaBaseDatos(db.name).resolve(nombreSeguro(table.name) + ".txt");
            Files.write(archivo, contenidoTabla(table).getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new RuntimeException("No se pudo guardar la tabla '" + table.name + "' en archivo TXT: " + e.getMessage());
        }
    }

    private static Path rutaBaseDatos(String dbName) {
        return Paths.get(STORAGE_DIR, nombreSeguro(dbName));
    }

    private static String nombreSeguro(String nombre) {
        return nombre.trim().replaceAll("[^a-zA-Z0-9_\\-]", "_");
    }

    private static String contenidoTabla(Table table) {
        StringBuilder sb = new StringBuilder();
        sb.append("TABLA: ").append(table.name).append(System.lineSeparator());
        sb.append("COLUMNAS:").append(System.lineSeparator());
        sb.append(String.join(" | ", table.columns)).append(System.lineSeparator());
        sb.append(System.lineSeparator());
        sb.append("FILAS:").append(System.lineSeparator());

        if (table.rows.isEmpty()) {
            sb.append("Sin registros").append(System.lineSeparator());
            return sb.toString();
        }

        sb.append(String.join(" | ", table.columns)).append(System.lineSeparator());
        for (Map<String, String> row : table.rows) {
            List<String> valores = new ArrayList<>();
            for (String col : table.columns) {
                valores.add(row.getOrDefault(col, "NULL"));
            }
            sb.append(String.join(" | ", valores)).append(System.lineSeparator());
        }
        return sb.toString();
    }

    private static List<String> dividirSentencias(String script) {
        List<String> sentencias = new ArrayList<>();
        StringBuilder actual = new StringBuilder();
        boolean enSimple = false, enDoble = false;
        for (int i = 0; i < script.length(); i++) {
            char c = script.charAt(i);
            if (!enSimple && !enDoble && c == '-' && i + 1 < script.length() && script.charAt(i + 1) == '-') {
                while (i < script.length() && script.charAt(i) != '\n') i++;
                continue;
            }
            actual.append(c);
            if (c == '\'' && !enDoble) enSimple = !enSimple;
            if (c == '"' && !enSimple) enDoble = !enDoble;
            if (c == ';' && !enSimple && !enDoble) {
                sentencias.add(actual.toString());
                actual.setLength(0);
            }
        }
        if (actual.toString().trim().length() > 0) sentencias.add(actual.toString());
        return sentencias;
    }

    private static List<String> separarPorComas(String text) {
        List<String> out = new ArrayList<>();
        StringBuilder sb = new StringBuilder();
        boolean enSimple = false, enDoble = false;
        int par = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '\'' && !enDoble) enSimple = !enSimple;
            if (c == '"' && !enSimple) enDoble = !enDoble;
            if (!enSimple && !enDoble) {
                if (c == '(') par++;
                if (c == ')') par--;
                if (c == ',' && par == 0) { out.add(sb.toString().trim()); sb.setLength(0); continue; }
            }
            sb.append(c);
        }
        if (sb.toString().trim().length() > 0) out.add(sb.toString().trim());
        return out;
    }

    private static String limpiarSentencia(String s) { return quitarPuntoFinal(s.trim()); }
    private static String quitarPuntoFinal(String s) { s = s.trim(); return s.endsWith(";") ? s.substring(0, s.length() - 1).trim() : s; }
    private static String limpiarIdent(String s) { return s.trim().replace("[", "").replace("]", ""); }
    private static String limpiarValor(String s) {
        s = s.trim();
        if ((s.startsWith("'") && s.endsWith("'")) || (s.startsWith("\"") && s.endsWith("\""))) return s.substring(1, s.length() - 1);
        return s;
    }
    private static boolean esNumero(String s) { if (s == null) return false; try { Double.parseDouble(s); return true; } catch (Exception e) { return false; } }
    private static String formatearNumero(double n) { if (Math.abs(n - Math.round(n)) < 0.000001) return String.valueOf((long)Math.round(n)); return String.format(Locale.US, "%.2f", n); }
    private static boolean esPalabraReservada(String s) { return s != null && Arrays.asList("where","join","group","order","inner","left","right","full").contains(s.toLowerCase(Locale.ROOT)); }

    private static class Database { String name; Map<String, Table> tables = new LinkedHashMap<>(); Database(String n) { name = n; } }
    private static class Table { String name; List<String> columns = new ArrayList<>(); List<Map<String, String>> rows = new ArrayList<>(); Table(String n) { name = n; } }
    private static class QueryParts {
        String selectPart, tableName, alias, joinTable, joinAlias, joinLeft, joinRight, whereColumn, whereOp, whereValue, groupBy;
        int top = 0;
    }

    public static class ExecutionResult {
        boolean ok;
        String message = "";
        List<String> messages = new ArrayList<>();
        List<QueryTable> tables = new ArrayList<>();
    }

    public static class QueryTable {
        String statement = "";
        List<String> columns = new ArrayList<>();
        List<List<String>> rows = new ArrayList<>();
    }
}
