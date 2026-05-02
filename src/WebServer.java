import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;
import java.io.*;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;

public class WebServer {

    public static void main(String[] args) throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress(8080), 0);

        server.createContext("/", new StaticHandler());
        server.createContext("/analyze", new AnalyzeHandler());
        server.createContext("/validate", new ValidateHandler());
        server.createContext("/execute", new ExecuteHandler());

        server.setExecutor(null);
        server.start();

        System.out.println("Servidor iniciado en http://localhost:8080");
    }

    static class StaticHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            String path = exchange.getRequestURI().getPath();

            if (path.equals("/")) {
                path = "/index.html";
            }

            String baseDir = "web";
            File file = new File(baseDir + path);

            if (!file.exists() || file.isDirectory()) {
                String response = "404 - No encontrado";
                exchange.sendResponseHeaders(404, response.getBytes().length);
                OutputStream os = exchange.getResponseBody();
                os.write(response.getBytes());
                os.close();
                return;
            }

            byte[] bytes = Files.readAllBytes(Paths.get(file.getPath()));
            exchange.getResponseHeaders().set("Content-Type", getContentType(path));
            exchange.sendResponseHeaders(200, bytes.length);

            OutputStream os = exchange.getResponseBody();
            os.write(bytes);
            os.close();
        }

        private String getContentType(String path) {
            if (path.endsWith(".html")) return "text/html; charset=UTF-8";
            if (path.endsWith(".css")) return "text/css; charset=UTF-8";
            if (path.endsWith(".js")) return "application/javascript; charset=UTF-8";
            return "text/plain; charset=UTF-8";
        }
    }

    static abstract class SqlPostHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            if (!exchange.getRequestMethod().equalsIgnoreCase("POST")) {
                sendJson(exchange, 405, "{\"ok\":false,\"message\":\"Método no permitido\"}");
                return;
            }

            String entrada = readRequestBody(exchange);
            String json = process(entrada);
            sendJson(exchange, 200, json);
        }

        protected abstract String process(String entrada);
    }

    static class AnalyzeHandler extends SqlPostHandler {
        @Override
        protected String process(String entrada) {
            return AnalyzerService.analizar(entrada);
        }
    }

    static class ValidateHandler extends SqlPostHandler {
        @Override
        protected String process(String entrada) {
            return AnalyzerService.validarEstructura(entrada);
        }
    }

    static class ExecuteHandler extends SqlPostHandler {
        @Override
        protected String process(String entrada) {
            return AnalyzerService.ejecutar(entrada);
        }
    }

    private static String readRequestBody(HttpExchange exchange) throws IOException {
        BufferedReader reader = new BufferedReader(
            new InputStreamReader(exchange.getRequestBody(), StandardCharsets.UTF_8)
        );

        StringBuilder body = new StringBuilder();
        String line;
        while ((line = reader.readLine()) != null) {
            body.append(line).append("\n");
        }
        return body.toString();
    }

    private static void sendJson(HttpExchange exchange, int status, String response) throws IOException {
        exchange.getResponseHeaders().set("Content-Type", "application/json; charset=UTF-8");
        byte[] bytes = response.getBytes(StandardCharsets.UTF_8);
        exchange.sendResponseHeaders(status, bytes.length);

        OutputStream os = exchange.getResponseBody();
        os.write(bytes);
        os.close();
    }
}
