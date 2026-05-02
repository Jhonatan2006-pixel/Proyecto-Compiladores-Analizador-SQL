import java.io.FileReader;

public class Main {
    public static void main(String[] args) {
        if (args.length == 0) {
            System.err.println("Uso: java Main <archivo_entrada>");
            System.exit(1);
        }

        try {
            FileReader fr = new FileReader(args[0]);
            Lexer lexer = new Lexer(fr);
            parser p = new parser(lexer);
            p.parse();
            System.out.println("Estructura válida");
        } catch (Exception e) {
            System.err.println(e.getMessage());
        }
    }
}