import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.HashMap;
import java.util.Map;

public class SimpleWebServer {

    // 服务器监听端口
    private static final int PORT = 8080;

    // 网站根目录
    private static final String WEB_ROOT = "www";

    // 常见文件类型
    private static final Map<String, String> CONTENT_TYPES = new HashMap<>();

    static {
        CONTENT_TYPES.put("html", "text/html; charset=UTF-8");
        CONTENT_TYPES.put("htm", "text/html; charset=UTF-8");
        CONTENT_TYPES.put("txt", "text/plain; charset=UTF-8");
        CONTENT_TYPES.put("css", "text/css; charset=UTF-8");
        CONTENT_TYPES.put("js", "application/javascript; charset=UTF-8");
        CONTENT_TYPES.put("json", "application/json; charset=UTF-8");
        CONTENT_TYPES.put("jpg", "image/jpeg");
        CONTENT_TYPES.put("jpeg", "image/jpeg");
        CONTENT_TYPES.put("png", "image/png");
        CONTENT_TYPES.put("gif", "image/gif");
        CONTENT_TYPES.put("ico", "image/x-icon");
    }

    public static void main(String[] args) {
        System.out.println("Simple Web Server is starting...");
        System.out.println("Listening on port: " + PORT);
        System.out.println("Web root: " + new File(WEB_ROOT).getAbsolutePath());

        File rootDir = new File(WEB_ROOT);
        if (!rootDir.exists()) {
            rootDir.mkdirs();
            System.out.println("Created web root directory: " + rootDir.getAbsolutePath());
        }

        try (ServerSocket serverSocket = new ServerSocket(PORT)) {
            while (true) {
                Socket clientSocket = serverSocket.accept();
                new Thread(() -> handleClient(clientSocket)).start();
            }
        } catch (IOException e) {
            System.out.println("Server startup failed: " + e.getMessage());
            e.printStackTrace();
        }
    }

    private static void handleClient(Socket clientSocket) {
        try (
                Socket socket = clientSocket;
                BufferedReader reader = new BufferedReader(
                        new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
                OutputStream outputStream = socket.getOutputStream()
        ) {
            // 1. 读取请求首行
            String requestLine = reader.readLine();
            if (requestLine == null || requestLine.isEmpty()) {
                return;
            }

            System.out.println("Request: " + requestLine);

            // 2. 读取请求头
            String line;
            while ((line = reader.readLine()) != null && !line.isEmpty()) {
                System.out.println("Header: " + line);
            }

            // 3. 解析请求行
            String[] parts = requestLine.split(" ");
            if (parts.length != 3) {
                send400(outputStream);
                return;
            }

            String method = parts[0];
            String path = parts[1];
            String httpVersion = parts[2];

            // 4. 校验 HTTP 版本
            if (!httpVersion.startsWith("HTTP/1.")) {
                send400(outputStream);
                return;
            }

            // 5. 只支持 GET
            if (!"GET".equalsIgnoreCase(method)) {
                send405(outputStream);
                return;
            }

            // 6. 去掉查询参数
            int queryIndex = path.indexOf('?');
            if (queryIndex != -1) {
                path = path.substring(0, queryIndex);
            }

            // 7. URL 解码
            path = URLDecoder.decode(path, StandardCharsets.UTF_8);

            // 8. 根路径默认访问 index.html
            if ("/".equals(path)) {
                path = "/index.html";
            }

            // 9. 去掉前导 /
            if (path.startsWith("/")) {
                path = path.substring(1);
            }

            File root = new File(WEB_ROOT).getCanonicalFile();
            File targetFile = new File(root, path).getCanonicalFile();

            // 10. 防止目录穿越
            if (!targetFile.getPath().startsWith(root.getPath())) {
                send403(outputStream);
                return;
            }

            // 11. 文件不存在
            if (!targetFile.exists() || !targetFile.isFile()) {
                send404(outputStream);
                return;
            }

            // 12. 返回文件内容
            byte[] body = Files.readAllBytes(targetFile.toPath());
            String contentType = getContentType(targetFile.getName());
            sendResponse(outputStream, "200 OK", contentType, body);

        } catch (Exception e) {
            System.out.println("Request handling failed: " + e.getMessage());
            e.printStackTrace();

            try {
                OutputStream outputStream = clientSocket.getOutputStream();
                send500(outputStream);
            } catch (IOException ignored) {
            }
        }
    }

    private static String getContentType(String fileName) {
        int dotIndex = fileName.lastIndexOf('.');
        if (dotIndex != -1 && dotIndex < fileName.length() - 1) {
            String ext = fileName.substring(dotIndex + 1).toLowerCase();
            return CONTENT_TYPES.getOrDefault(ext, "application/octet-stream");
        }
        return "application/octet-stream";
    }

    private static void sendResponse(OutputStream outputStream, String status,
                                     String contentType, byte[] body) throws IOException {
        String headers =
                "HTTP/1.1 " + status + "\r\n" +
                "Content-Type: " + contentType + "\r\n" +
                "Content-Length: " + body.length + "\r\n" +
                "Connection: close\r\n" +
                "\r\n";

        outputStream.write(headers.getBytes(StandardCharsets.UTF_8));
        outputStream.write(body);
        outputStream.flush();
    }

    private static void sendTextResponse(OutputStream outputStream, String status, String html)
            throws IOException {
        byte[] body = html.getBytes(StandardCharsets.UTF_8);
        sendResponse(outputStream, status, "text/html; charset=UTF-8", body);
    }

    private static void send400(OutputStream outputStream) throws IOException {
        sendTextResponse(outputStream, "400 Bad Request",
                "<html><head><meta charset='UTF-8'><title>400 Bad Request</title></head>" +
                "<body><h1>400 Bad Request</h1><p>请求格式错误。</p></body></html>");
    }

    private static void send403(OutputStream outputStream) throws IOException {
        sendTextResponse(outputStream, "403 Forbidden",
                "<html><head><meta charset='UTF-8'><title>403 Forbidden</title></head>" +
                "<body><h1>403 Forbidden</h1><p>禁止访问该资源。</p></body></html>");
    }

    private static void send404(OutputStream outputStream) throws IOException {
        File custom404 = new File(WEB_ROOT, "404.html");

        if (custom404.exists() && custom404.isFile()) {
            byte[] body = Files.readAllBytes(custom404.toPath());
            sendResponse(outputStream, "404 Not Found", "text/html; charset=UTF-8", body);
            return;
        }

        sendTextResponse(outputStream, "404 Not Found",
                "<html><head><meta charset='UTF-8'><title>404 Not Found</title></head>" +
                "<body><h1>404 Not Found</h1><p>请求的文件不存在。</p></body></html>");
    }

    private static void send405(OutputStream outputStream) throws IOException {
        sendTextResponse(outputStream, "405 Method Not Allowed",
                "<html><head><meta charset='UTF-8'><title>405 Method Not Allowed</title></head>" +
                "<body><h1>405 Method Not Allowed</h1><p>服务器仅支持 GET 请求。</p></body></html>");
    }

    private static void send500(OutputStream outputStream) throws IOException {
        sendTextResponse(outputStream, "500 Internal Server Error",
                "<html><head><meta charset='UTF-8'><title>500 Internal Server Error</title></head>" +
                "<body><h1>500 Internal Server Error</h1><p>服务器内部错误。</p></body></html>");
    }
}